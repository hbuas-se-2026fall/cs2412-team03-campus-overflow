#!/usr/bin/env node
/**
 * 业务链路 22 步 API 回归脚本（qa-flow.http 的自动化版）。
 *
 * 对运行中的后端按 docs/05-质量/smoke/qa-flow.http 的 22 步顺序逐项打真实接口：
 * 健康检查 → CSRF → 登录 → 课程列表 → 我的课程 → 加入课程 → 提问 → 问题列表 →
 * 问题详情 → 回答 → 自投拒绝(+1) → 自投拒绝(-1) → 采纳 → 声誉档案 → 声誉流水 →
 * 排行榜 → 中文检索 → 相关推荐 → 通知中心 → 未读数 → 登出 → 登出后 /me 401。
 * 每步打印 PASS/FAIL/SKIP + HTTP 状态码 + 关键字段，最后汇总；
 * 有 FAIL 退出码 1，后端连不上退出码 2，全部通过（SKIP 不计失败）退出码 0。
 * 零依赖，只用 Node >= 18 的原生 fetch。
 *
 * 与 .http 版的两处刻意差异（为让断言真正成立）：
 *   1. 双账号：提问者 2023001 提问并采纳，回答者 2023002 回答。
 *      .http 单账号自问自答时，采纳声誉增量按 ReputationRulebook 为 0，
 *      第 15 步「流水应有 +15」永远不成立；双账号后回答者真实 +15，
 *      第 19/20 步通知也从「提问者 0 条」变成可断言的「回答者收到采纳通知」。
 *      自投拒绝两步（11/12）改由回答者对自己的回答投票，语义不变（422 QA-1015）。
 *   2. 提问标题带运行戳（runId），每次运行新建一个问题，流程自洽、可重复运行；
 *      检索步按「跳表」命中本次问题 id 断言，不依赖种子数据里恰好有同名问题。
 *
 * 异步投影（声誉流水/排行榜/搜索索引/通知走事件发件箱）相关步骤带轮询重试，
 * 默认最多等约 15 秒；超时仍不满足记 FAIL 并打印最后一次响应摘要，不假装通过。
 * 前置步骤失败时，依赖它的后续步骤记 SKIP 并说明原因（汇总仍因 FAIL 以 1 退出）。
 *
 * 前置：后端以 demo profile 运行（种子账号来自 DemoDataSeeder），例如：
 *   docker compose -f deploy/docker-compose.yml up -d --build mysql redis backend
 *   # compose 默认 SPRING_PROFILES_ACTIVE=prod,demo，会灌入演示数据
 * 或本地：mvn spring-boot:run -pl co-bootstrap -Dspring-boot.run.profiles=dev,demo
 *
 * 用法：
 *   node scripts/qa-flow-regression.mjs
 *   QA_FLOW_BASE_URL=http://localhost:8080 QA_FLOW_PASSWORD=<demo 统一密码> node scripts/qa-flow-regression.mjs
 *
 * 环境变量：
 *   QA_FLOW_BASE_URL  后端地址，默认 http://localhost:8080（application.yml SERVER_PORT 默认 8080）
 *   QA_FLOW_PASSWORD  种子账号统一密码；默认取 DemoDataSeeder 的演示密码（见 auth.http 头部），
 *                     非演示环境务必用环境变量覆盖，不要把真实密码写进仓库。
 *   QA_FLOW_ASKER / QA_FLOW_ANSWERER  提问者/回答者账号，默认 2023001/2023002
 *
 * 副作用与幂等：每次运行新增 1 个问题 + 1 个回答，回答者声誉 +15、未读通知 +1，
 * 这是链路本身的业务结果，不做清理（软删除问题会让证据不可复查）；
 * join 重复执行返回 409 属正常，脚本容忍。断言全部以本次运行的增量/新 id 为准，
 * 重复运行不误报。
 */

const BASE = (process.env.QA_FLOW_BASE_URL || process.env.E2_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
const PASSWORD = process.env.QA_FLOW_PASSWORD || process.env.E2_PASSWORD || 'Campus2026'; // DemoDataSeeder 演示密码，非生产凭据
const ASKER = process.env.QA_FLOW_ASKER || '2023001';
const ANSWERER = process.env.QA_FLOW_ANSWERER || '2023002';
const TIMEOUT_MS = 10_000;
const POLL_TRIES = 15;
const POLL_INTERVAL_MS = 1_000;
const RUN_ID = Date.now().toString(36);

const results = [];
function record(step, name, status, detail) {
  results.push({ step, name, status });
  console.log(`${status} [${step}/22] ${name}${detail ? ` — ${detail}` : ''}`);
  return status === 'PASS';
}
const pass = (step, name, detail) => record(step, name, 'PASS', detail);
const fail = (step, name, detail) => record(step, name, 'FAIL', detail);
const skip = (step, name, detail) => record(step, name, 'SKIP', detail);

/** 带 cookie jar 的最小 HTTP 客户端：自动保存/回送 SESSION 与 XSRF-TOKEN（与 e2-regression.mjs 同模式）。 */
class Client {
  constructor() {
    this.cookies = new Map();
    this.csrfHeader = 'X-XSRF-TOKEN';
    this.csrfToken = null;
  }

  #storeCookies(res) {
    const raw = typeof res.headers.getSetCookie === 'function'
      ? res.headers.getSetCookie()
      : [res.headers.get('set-cookie')].filter(Boolean);
    for (const line of raw) {
      const pair = line.split(';', 1)[0];
      const eq = pair.indexOf('=');
      if (eq > 0) this.cookies.set(pair.slice(0, eq).trim(), pair.slice(eq + 1).trim());
    }
  }

  async request(method, path, body) {
    if (method !== 'GET' && !this.csrfToken) await this.refreshCsrf();
    const headers = {};
    if (this.cookies.size) {
      headers.Cookie = [...this.cookies].map(([k, v]) => `${k}=${v}`).join('; ');
    }
    if (method !== 'GET' && this.csrfToken) headers[this.csrfHeader] = this.csrfToken;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    const res = await fetch(`${BASE}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
    this.#storeCookies(res);
    const text = await res.text();
    let data;
    try { data = text ? JSON.parse(text) : undefined; } catch { data = text; }
    return { status: res.status, data };
  }

  async refreshCsrf() {
    const { status, data } = await this.request('GET', '/api/v1/auth/csrf');
    if (status === 200 && data?.token) {
      // CSRF 双提交校验须回送 XSRF-TOKEN Cookie 原始值，响应体 token 为掩码值，直接回送会 403（与前端 api.ts 一致）。
      this.csrfToken = decodeURIComponent(this.cookies.get('XSRF-TOKEN') ?? data.token);
      if (data.headerName) this.csrfHeader = data.headerName;
    }
    return status;
  }

  /** 全新会话登录：取 CSRF → 登录（SESSION 轮换）→ 再取一次 CSRF 供后续 POST 使用。 */
  async login(username) {
    this.cookies.clear();
    this.csrfToken = null;
    await this.refreshCsrf();
    const res = await this.request('POST', '/api/v1/auth/login', { username, password: PASSWORD });
    if (res.status === 200) await this.refreshCsrf();
    return res;
  }
}

const brief = (data) => {
  const s = typeof data === 'string' ? data : JSON.stringify(data);
  return s && s.length > 160 ? `${s.slice(0, 160)}…` : s;
};
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** 轮询直到 predicate(响应) 为真或次数耗尽；返回最后一次响应。 */
async function poll(fn, predicate) {
  let last;
  for (let i = 0; i < POLL_TRIES; i++) {
    last = await fn();
    if (predicate(last)) return { res: last, tries: i + 1, ok: true };
    if (i < POLL_TRIES - 1) await sleep(POLL_INTERVAL_MS);
  }
  return { res: last, tries: POLL_TRIES, ok: false };
}

async function main() {
  console.log(`业务链路 22 步回归 @ ${BASE}（runId=${RUN_ID}，${new Date().toISOString()}）`);
  const asker = new Client();
  const answerer = new Client();
  const ctx = {}; // courseId / questionId / answerId / askerId / answererId / 基线值

  // 1. 健康检查（同时作连通性预检：连不上直接以 2 退出，不逐项刷 FAIL）
  try {
    const health = await asker.request('GET', '/actuator/health');
    if (health.status === 200 && health.data?.status === 'UP') {
      pass(1, '健康检查', `HTTP 200 status=UP`);
    } else {
      fail(1, '健康检查', `HTTP ${health.status} ${brief(health.data)}`);
    }
  } catch (err) {
    console.error(`\n无法连接后端 ${BASE}（${err?.cause?.code || err.message}）。`);
    console.error('请先起后端（demo profile），例如：');
    console.error('  docker compose -f deploy/docker-compose.yml up -d --build mysql redis backend');
    console.error('或本地：mvn spring-boot:run -pl co-bootstrap -Dspring-boot.run.profiles=dev,demo');
    process.exit(2);
  }

  // 2. 取 CSRF Token
  {
    const status = await asker.refreshCsrf();
    if (status === 200 && asker.csrfToken) pass(2, '取 CSRF Token', `HTTP 200 header=${asker.csrfHeader}`);
    else fail(2, '取 CSRF Token', `HTTP ${status}`);
  }

  // 3. 登录（提问者）
  {
    const res = await asker.login(ASKER);
    ctx.askerId = res.data?.id;
    if (res.status === 200 && ctx.askerId) {
      pass(3, '登录（提问者）', `HTTP 200 id=${ctx.askerId} username=${res.data.username} role=${res.data.role}`);
    } else {
      fail(3, '登录（提问者）', `HTTP ${res.status} ${brief(res.data)}`);
    }
  }
  const askerReady = Boolean(ctx.askerId);
  const needAsker = (step, name) => (askerReady ? false : (skip(step, name, '提问者登录失败，前置不满足'), true));

  // 4. 课程列表：取第一门（优先种子课 CS2001）作为本次 courseId，不再手工回填
  if (!needAsker(4, '课程列表')) {
    const res = await asker.request('GET', '/api/v1/courses');
    const courses = Array.isArray(res.data) ? res.data : [];
    const course = courses.find((c) => c.code === 'CS2001') ?? courses[0];
    ctx.courseId = course?.id;
    if (res.status === 200 && ctx.courseId) {
      pass(4, '课程列表', `HTTP 200 共 ${courses.length} 门，选用 courseId=${ctx.courseId}（${course.code} ${course.name}）`);
    } else {
      fail(4, '课程列表', `HTTP ${res.status} ${brief(res.data)}`);
    }
  }

  // 5. 我的课程
  if (!needAsker(5, '我的课程')) {
    const res = await asker.request('GET', '/api/v1/courses/mine');
    const mine = Array.isArray(res.data) ? res.data : null;
    if (res.status === 200 && mine) {
      const joined = mine.some((c) => c.id === ctx.courseId);
      pass(5, '我的课程', `HTTP 200 共 ${mine.length} 门，含选用课程=${joined}`);
    } else {
      fail(5, '我的课程', `HTTP ${res.status} ${brief(res.data)}`);
    }
  }

  // 6. 加入课程（204 成功 / 409 已是成员，均正常）
  if (!ctx.courseId) {
    skip(6, '加入课程', '未取到 courseId，前置不满足');
  } else if (!needAsker(6, '加入课程')) {
    const res = await asker.request('POST', `/api/v1/courses/${ctx.courseId}/join`);
    if (res.status === 204 || res.status === 409) {
      pass(6, '加入课程', `HTTP ${res.status}${res.status === 409 ? '（已是成员）' : ''} courseId=${ctx.courseId}`);
    } else {
      fail(6, '加入课程', `HTTP ${res.status} ${brief(res.data)}`);
    }
  }

  // 7. 提问（标题带 runId，每次新建，流程自洽）
  const title = `冒烟回归 ${RUN_ID}：跳表的查找为什么是 O(log n)`;
  if (!ctx.courseId) {
    skip(7, '提问', '未取到 courseId，前置不满足');
  } else if (!needAsker(7, '提问')) {
    const res = await asker.request('POST', '/api/v1/questions', {
      courseId: ctx.courseId,
      title,
      body: '想确认一下这个结论的推导过程，以及最坏情况的边界。（qa-flow 回归脚本自动发布）',
      tags: ['数据结构', '算法'],
    });
    ctx.questionId = res.data?.id;
    if (res.status === 201 && ctx.questionId) pass(7, '提问', `HTTP 201 questionId=${ctx.questionId}`);
    else fail(7, '提问', `HTTP ${res.status} ${brief(res.data)}`);
  }
  const needQuestion = (step, name) => (ctx.questionId ? false : (skip(step, name, '提问失败，前置不满足'), true));

  // 8. 问题列表（按课程过滤，应含本次问题）
  if (!needQuestion(8, '问题列表（按课程过滤）')) {
    const res = await asker.request('GET', `/api/v1/questions?courseId=${ctx.courseId}&page=1&size=20`);
    const items = res.data?.items ?? [];
    const found = items.some((q) => q.id === ctx.questionId);
    if (res.status === 200 && found) {
      pass(8, '问题列表（按课程过滤）', `HTTP 200 total=${res.data.total} 含 questionId=${ctx.questionId}`);
    } else {
      fail(8, '问题列表（按课程过滤）', `HTTP ${res.status} total=${res.data?.total} 含本次问题=${found}`);
    }
  }

  // 9. 问题详情
  if (!needQuestion(9, '问题详情')) {
    const res = await asker.request('GET', `/api/v1/questions/${ctx.questionId}`);
    if (res.status === 200 && res.data?.id === ctx.questionId && res.data?.title === title) {
      pass(9, '问题详情', `HTTP 200 tags=${JSON.stringify(res.data.tags)} answerCount=${res.data.answerCount}`);
    } else {
      fail(9, '问题详情', `HTTP ${res.status} ${brief(res.data)}`);
    }
  }

  // 10. 回答（回答者账号；先记录其声誉/未读基线，供 14/15/20 步增量断言）
  if (!needQuestion(10, '回答')) {
    const login = await answerer.login(ANSWERER);
    ctx.answererId = login.data?.id;
    if (login.status !== 200 || !ctx.answererId) {
      fail(10, '回答', `回答者登录 HTTP ${login.status} ${brief(login.data)}`);
    } else {
      const profile = await answerer.request('GET', `/api/v1/users/${ctx.answererId}/reputation`);
      ctx.reputationBefore = profile.data?.reputation;
      const unread = await answerer.request('GET', '/api/v1/notifications/unread-count');
      ctx.unreadBefore = unread.data?.count;
      const res = await answerer.request('POST', `/api/v1/questions/${ctx.questionId}/answers`, {
        body: '每一层索引把候选区间折半，层数是 log2(n)，每层内部操作是常数，所以整体 O(log n)。（qa-flow 回归脚本自动回答）',
      });
      ctx.answerId = res.data?.id;
      if (res.status === 201 && ctx.answerId) {
        pass(10, '回答', `HTTP 201 answerId=${ctx.answerId} 回答者 id=${ctx.answererId} 声誉基线=${ctx.reputationBefore} 未读基线=${ctx.unreadBefore}`);
      } else {
        fail(10, '回答', `HTTP ${res.status} ${brief(res.data)}`);
      }
    }
  }
  const needAnswer = (step, name) => (ctx.answerId ? false : (skip(step, name, '回答失败，前置不满足'), true));

  // 11/12. 回答者给自己的回答投票 ±1：均应 422 QA-1015
  for (const [step, value] of [[11, 1], [12, -1]]) {
    const name = `给自己的回答投票（${value > 0 ? '+1' : '-1'}）应被拒绝`;
    if (!needAnswer(step, name)) {
      const res = await answerer.request('PUT', '/api/v1/votes', {
        targetType: 'ANSWER', targetId: ctx.answerId, value,
      });
      if (res.status === 422 && res.data?.code === 'QA-1015') {
        pass(step, name, `HTTP 422 code=QA-1015`);
      } else {
        fail(step, name, `HTTP ${res.status} ${brief(res.data)}（期望 422 QA-1015）`);
      }
    }
  }

  // 13. 采纳最佳答案（提问者采纳回答者的回答，声誉 +15 由异步投影结算）
  if (!needAnswer(13, '采纳最佳答案')) {
    const res = await asker.request('PUT', `/api/v1/questions/${ctx.questionId}/accepted-answer`, {
      answerId: ctx.answerId,
    });
    if (res.status === 204) pass(13, '采纳最佳答案', `HTTP 204 questionId=${ctx.questionId} answerId=${ctx.answerId}`);
    else fail(13, '采纳最佳答案', `HTTP ${res.status} ${brief(res.data)}`);
  }

  // 14. 回答者声誉档案：本人可见积分字段，且声誉应较基线 +15（轮询等异步结算）
  if (!needAnswer(14, '声誉档案（回答者）')) {
    const { res, tries, ok } = await poll(
      () => answerer.request('GET', `/api/v1/users/${ctx.answererId}/reputation`),
      (r) => r.status === 200 && typeof ctx.reputationBefore === 'number'
        && r.data?.reputation === ctx.reputationBefore + 15,
    );
    const pointsVisible = res.data?.availablePoints !== null && res.data?.availablePoints !== undefined;
    if (ok && pointsVisible) {
      pass(14, '声誉档案（回答者）', `HTTP 200 reputation ${ctx.reputationBefore}→${res.data.reputation}（+15，轮询 ${tries} 次）availablePoints=${res.data.availablePoints}`);
    } else {
      fail(14, '声誉档案（回答者）', `HTTP ${res.status} reputation=${res.data?.reputation} 基线=${ctx.reputationBefore} 期望 +15，availablePoints=${res.data?.availablePoints}`);
    }
  }

  // 15. 回答者声誉流水：应有本次采纳的 +15 记录（reason=ANSWER_ACCEPTED，refId=answerId）
  if (!needAnswer(15, '声誉流水（回答者）')) {
    const { res, tries, ok } = await poll(
      () => answerer.request('GET', `/api/v1/users/${ctx.answererId}/reputation/ledger?page=1&size=20`),
      (r) => r.status === 200 && (r.data?.items ?? []).some(
        (e) => e.reason === 'ANSWER_ACCEPTED' && e.delta === 15 && e.refId === ctx.answerId,
      ),
    );
    if (ok) {
      pass(15, '声誉流水（回答者）', `HTTP 200 含 ANSWER_ACCEPTED +15 refId=${ctx.answerId}（轮询 ${tries} 次）`);
    } else {
      fail(15, '声誉流水（回答者）', `HTTP ${res.status} total=${res.data?.total} 未找到本次 +15 记录 ${brief(res.data?.items?.slice(0, 3))}`);
    }
  }

  // 16. 排行榜（周榜）：只含正分、名次连续，回答者应凭本次 +15 在榜
  if (!needAnswer(16, '排行榜（周榜）')) {
    const { res, tries, ok } = await poll(
      () => asker.request('GET', '/api/v1/leaderboard?period=week&limit=100'),
      (r) => r.status === 200 && Array.isArray(r.data) && r.data.some((e) => e.userId === ctx.answererId),
    );
    const entries = Array.isArray(res.data) ? res.data : [];
    const ranksOk = entries.every((e, i) => e.rank === i + 1 && e.score > 0);
    const me = entries.find((e) => e.userId === ctx.answererId);
    if (ok && ranksOk) {
      pass(16, '排行榜（周榜）', `HTTP 200 共 ${entries.length} 人，回答者 rank=${me.rank} score=${me.score}（轮询 ${tries} 次）`);
    } else {
      fail(16, '排行榜（周榜）', `HTTP ${res.status} 共 ${entries.length} 人，回答者在榜=${Boolean(me)} 名次/正分校验=${ranksOk}`);
    }
  }

  // 17. 中文全文检索：搜「跳表」应命中本次问题（索引异步投影，轮询）
  if (!needQuestion(17, '中文全文检索')) {
    const { res, tries, ok } = await poll(
      () => asker.request('GET', `/api/v1/search/questions?q=${encodeURIComponent('跳表')}&page=1&size=50`),
      (r) => r.status === 200 && (r.data?.items ?? []).some((q) => q.id === ctx.questionId),
    );
    if (ok) {
      pass(17, '中文全文检索', `HTTP 200 q=跳表 total=${res.data.total} 命中 questionId=${ctx.questionId}（轮询 ${tries} 次）`);
    } else {
      fail(17, '中文全文检索', `HTTP ${res.status} q=跳表 total=${res.data?.total} 未命中本次问题`);
    }
  }

  // 18. 相关问题推荐：应非空（种子问题同享「数据结构」标签）、不含自身、相似度降序
  if (!needQuestion(18, '相关问题推荐')) {
    const { res, tries, ok } = await poll(
      () => asker.request('GET', `/api/v1/questions/${ctx.questionId}/related?limit=5`),
      (r) => r.status === 200 && Array.isArray(r.data) && r.data.length > 0,
    );
    const related = Array.isArray(res.data) ? res.data : [];
    const sorted = related.every((r, i) => i === 0 || related[i - 1].similarity >= r.similarity);
    const noSelf = related.every((r) => r.id !== ctx.questionId);
    if (ok && sorted && noSelf) {
      pass(18, '相关问题推荐', `HTTP 200 共 ${related.length} 条，首条 id=${related[0].id} similarity=${related[0].similarity}（轮询 ${tries} 次）`);
    } else {
      fail(18, '相关问题推荐', `HTTP ${res.status} 共 ${related.length} 条 降序=${sorted} 不含自身=${noSelf}`);
    }
  }

  // 19. 通知中心（回答者）：应收到本次采纳通知，link 指向本次问题
  if (!needAnswer(19, '通知中心（回答者）')) {
    const { res, tries, ok } = await poll(
      () => answerer.request('GET', '/api/v1/notifications?page=1&size=20'),
      (r) => r.status === 200 && (r.data?.items ?? []).some(
        (n) => n.type === 'ANSWER_ACCEPTED' && n.link === `/questions/${ctx.questionId}`,
      ),
    );
    if (ok) {
      pass(19, '通知中心（回答者）', `HTTP 200 total=${res.data.total} 含 ANSWER_ACCEPTED link=/questions/${ctx.questionId}（轮询 ${tries} 次）`);
    } else {
      fail(19, '通知中心（回答者）', `HTTP ${res.status} total=${res.data?.total} 未找到本次采纳通知`);
    }
  }

  // 20. 未读数（回答者）：应较基线至少 +1（本次采纳通知未读）
  if (!needAnswer(20, '未读数（回答者）')) {
    const { res, tries, ok } = await poll(
      () => answerer.request('GET', '/api/v1/notifications/unread-count'),
      (r) => r.status === 200 && typeof ctx.unreadBefore === 'number' && r.data?.count >= ctx.unreadBefore + 1,
    );
    if (ok) {
      pass(20, '未读数（回答者）', `HTTP 200 count ${ctx.unreadBefore}→${res.data.count}（轮询 ${tries} 次）`);
    } else {
      fail(20, '未读数（回答者）', `HTTP ${res.status} count=${res.data?.count} 基线=${ctx.unreadBefore} 期望至少 +1`);
    }
  }

  // 21. 登出（提问者）
  if (!needAsker(21, '登出')) {
    const res = await asker.request('POST', '/api/v1/auth/logout');
    if (res.status === 204) pass(21, '登出', 'HTTP 204');
    else fail(21, '登出', `HTTP ${res.status} ${brief(res.data)}`);
  }

  // 22. 登出后再查 /me：期望 401
  if (!needAsker(22, '登出后再查 /me')) {
    const res = await asker.request('GET', '/api/v1/auth/me');
    if (res.status === 401) pass(22, '登出后再查 /me', `HTTP 401 code=${res.data?.code ?? '-'}`);
    else fail(22, '登出后再查 /me', `HTTP ${res.status} ${brief(res.data)}（期望 401）`);
  }

  // 清理：回答者登出（不计步数，失败不影响结论）
  try { await answerer.request('POST', '/api/v1/auth/logout'); } catch { /* 忽略 */ }

  const passed = results.filter((r) => r.status === 'PASS').length;
  const failed = results.filter((r) => r.status === 'FAIL');
  const skipped = results.filter((r) => r.status === 'SKIP');
  console.log(`\n汇总：${passed}/22 PASS，${failed.length} FAIL，${skipped.length} SKIP（runId=${RUN_ID}，questionId=${ctx.questionId ?? '-'}）`);
  if (failed.length) console.log(`FAIL 步骤：${failed.map((r) => `${r.step}.${r.name}`).join('；')}`);
  if (skipped.length) console.log(`SKIP 步骤：${skipped.map((r) => `${r.step}.${r.name}`).join('；')}`);
  process.exit(failed.length ? 1 : 0);
}

main().catch((err) => {
  console.error(`脚本异常：${err?.cause?.code || err.message}`);
  process.exit(2);
});
