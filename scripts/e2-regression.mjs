#!/usr/bin/env node
/**
 * E2 五项修复 API 回归脚本（Refs #184）。
 *
 * 对运行中的后端逐项打真实接口，打印 PASS/FAIL + HTTP 状态码 + 关键字段，
 * 最后汇总；有 FAIL 时退出码为 1，后端连不上时退出码为 2，全部通过为 0。
 * 零依赖，只用 Node >= 18 的原生 fetch。
 *
 * 五项与预期（基线：develop 未合并对应修复 PR 时）：
 *   #179 排行榜总榜应包含 0 声誉种子用户        —— 修复 #187 未合并时预期 FAIL
 *   #180 通知列表结构/link 字段 + 不存在题目 404 —— 预期 PASS（前端兜底另靠截图）
 *   #181 join 课程后「我的课程」与 myRole 一致   —— 预期 PASS（重复 join 返回 409 属正常）
 *   #182 悬赏：过小积分被拒、合法积分可发起     —— 预期 PASS（API 层；弹窗是前端 #191）
 *   #183 管理员/学生/教师三方权限边界            —— 预期 PASS（API 层；入口 UI 是 #193）
 *
 * 前置：后端以 demo profile 运行（种子账号来自 DemoDataSeeder），例如：
 *   docker compose -f deploy/docker-compose.yml up -d --build mysql redis backend
 *   # compose 默认 SPRING_PROFILES_ACTIVE=prod,demo，会灌入演示数据
 * 或本地：mvn spring-boot:run -pl co-bootstrap -Dspring-boot.run.profiles=dev,demo
 *
 * 用法：
 *   node scripts/e2-regression.mjs
 *   E2_BASE_URL=http://localhost:8080 E2_PASSWORD=<demo 统一密码> node scripts/e2-regression.mjs
 *
 * 环境变量：
 *   E2_BASE_URL   后端地址，默认 http://localhost:8080（application.yml SERVER_PORT 默认 8080）
 *   E2_PASSWORD   种子账号统一密码；默认取 DemoDataSeeder 的演示密码（见 auth.http 头部），
 *                 非演示环境务必用环境变量覆盖，不要把真实密码写进仓库。
 *   E2_STUDENT / E2_STUDENT2 / E2_TEACHER / E2_ADMIN  账号，默认 2023001/2023002/T2001/admin01
 *
 * 副作用与幂等：#181 的 join 重复执行返回 409，脚本容忍；#182 用教师账号在
 * 「尚无进行中悬赏的开放问题」上发起 10 积分 / 1 天的最小悬赏（教师初始积分 1000，
 * 冻结 10 分不影响后续断言，1 天后到期自动退款）；重复运行时若所有开放问题都已有
 * 进行中悬赏，则改为校验既有悬赏，不再重复发起。
 */

const BASE = (process.env.E2_BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
const PASSWORD = process.env.E2_PASSWORD || 'Campus2026'; // DemoDataSeeder 演示密码，非生产凭据
const ACCOUNTS = {
  student: process.env.E2_STUDENT || '2023001',
  student2: process.env.E2_STUDENT2 || '2023002',
  teacher: process.env.E2_TEACHER || 'T2001',
  admin: process.env.E2_ADMIN || 'admin01',
};
const TIMEOUT_MS = 10_000;

const results = [];
function check(issue, name, ok, detail) {
  results.push({ issue, name, ok: Boolean(ok) });
  console.log(`${ok ? 'PASS' : 'FAIL'} [${issue}] ${name}${detail ? ` — ${detail}` : ''}`);
  return Boolean(ok);
}

/** 带 cookie jar 的最小 HTTP 客户端：自动保存/回送 SESSION 与 XSRF-TOKEN。 */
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

async function section(issue, title, fn) {
  console.log(`\n== ${issue} ${title} ==`);
  try {
    await fn();
  } catch (err) {
    check(issue, `${title}（执行异常）`, false, err?.cause?.code || err.message);
  }
}

async function main() {
  console.log(`E2 五项 API 回归 @ ${BASE}（${new Date().toISOString()}）`);

  // 预检：后端不可达时给清晰提示并以 2 退出，不逐项刷 FAIL。
  try {
    const health = await new Client().request('GET', '/actuator/health');
    console.log(`健康检查 GET /actuator/health — HTTP ${health.status} ${brief(health.data)}`);
  } catch (err) {
    console.error(`\n无法连接后端 ${BASE}（${err?.cause?.code || err.message}）。`);
    console.error('请先起全栈（demo profile），例如：');
    console.error('  docker compose -f deploy/docker-compose.yml up -d --build mysql redis backend');
    console.error('或确认 E2_BASE_URL 指向正在运行的后端后重试。');
    process.exit(2);
  }

  const student = new Client();
  const loginRes = await student.login(ACCOUNTS.student);
  if (!check('#184', `学生 ${ACCOUNTS.student} 登录`, loginRes.status === 200,
    `HTTP ${loginRes.status} role=${loginRes.data?.role} displayName=${loginRes.data?.displayName}`)) {
    console.error('学生登录失败，后续断言无意义，终止。检查 demo profile 与 E2_PASSWORD。');
    process.exit(1);
  }

  // #179：总榜（period=all）必须包含 0 分用户且不出现负分。
  // 探针不绑定具体账号：0 分只取决于「这个账号在当前种子下有没有声誉事件」，
  // #212 扩种子后小刚（2023003）已由投票/采纳累到 35 分，绑死 displayName 会把
  // 「种子改动」误报成产品缺陷。要指定账号时用 E2_ZERO_USER 覆盖。
  await section('#179', '排行榜 0 声誉用户', async () => {
    const { status, data } = await student.request('GET', '/api/v1/leaderboard?period=all&limit=100');
    const entries = Array.isArray(data) ? data : [];
    check('#179', '总榜接口返回数组', status === 200 && Array.isArray(data),
      `HTTP ${status} 条目=${entries.length} ${brief(entries.map((e) => `${e.displayName}:${e.score}`))}`);
    const zeroEntries = entries.filter((e) => e.score === 0);
    check('#179', '总榜至少有一个 0 分用户', zeroEntries.length > 0,
      zeroEntries.length
        ? `0 分条目=${brief(zeroEntries.map((e) => `${e.displayName}(rank=${e.rank})`))}`
        : '榜单无 0 分条目（#187 未合并时预期如此）');
    const pinned = process.env.E2_ZERO_USER;
    if (pinned) {
      check('#179', `指定的 0 分用户「${pinned}」在总榜`, entries.some((e) => e.displayName === pinned && e.score === 0),
        `实际=${brief(entries.filter((e) => e.displayName === pinned).map((e) => `${e.displayName}:${e.score}`)) || '未上榜;'}`);
    }
    const negatives = entries.filter((e) => e.score < 0);
    check('#179', '总榜不含负分条目', negatives.length === 0,
      negatives.length ? brief(negatives.map((e) => `${e.displayName}:${e.score}`)) : '无负分条目');
  });

  // #180：通知结构与 link；不存在的题目应 404（前端「目标不存在」兜底的前提）。
  // 用小红（2023002）：种子数据中其回答被采纳/认证，应已有通知。
  await section('#180', '通知跳转与目标不存在', async () => {
    const c = new Client();
    const login = await c.login(ACCOUNTS.student2);
    check('#180', `学生 ${ACCOUNTS.student2} 登录`, login.status === 200, `HTTP ${login.status}`);
    const { status, data } = await c.request('GET', '/api/v1/notifications?page=1&size=20');
    const items = Array.isArray(data?.items) ? data.items : [];
    check('#180', '通知列表分页结构', status === 200 && Array.isArray(data?.items) && typeof data?.total === 'number',
      `HTTP ${status} total=${data?.total} items=${items.length}`);
    const linked = items.filter((n) => typeof n.link === 'string' && /^\/questions\/\d+$/.test(n.link));
    check('#180', '通知含可跳转 link', linked.length > 0,
      linked.length ? `示例 type=${linked[0].type} link=${linked[0].link}` : `无 /questions/{id} 形式的 link：${brief(items)}`);
    const missing = await c.request('GET', '/api/v1/questions/999999999');
    check('#180', '不存在的题目返回 404', missing.status === 404,
      `HTTP ${missing.status} code=${missing.data?.code} detail=${missing.data?.detail}`);
  });

  // #181：join 后「我的课程」与课程列表 myRole 两视图一致。种子学生已加入 CS2001，
  // 重复 join 返回 409（ID-2005），与首次 204 同样视为已加入。
  let courseId;
  await section('#181', '我的课程 / 已加入状态', async () => {
    const list = await student.request('GET', '/api/v1/courses');
    const courses = Array.isArray(list.data) ? list.data : [];
    const course = courses.find((c) => c.code === 'CS2001') || courses[0];
    check('#181', '课程列表非空', list.status === 200 && Boolean(course),
      `HTTP ${list.status} 课程数=${courses.length}`);
    if (!course) return;
    courseId = course.id;
    const join = await student.request('POST', `/api/v1/courses/${courseId}/join`);
    check('#181', `join 课程 ${course.code}`, join.status === 204 || join.status === 409,
      `HTTP ${join.status}${join.status === 409 ? '（已是成员，幂等）' : ''} code=${join.data?.code ?? '-'}`);
    const mine = await student.request('GET', '/api/v1/courses/mine');
    const mineList = Array.isArray(mine.data) ? mine.data : [];
    check('#181', '我的课程包含该课', mine.status === 200 && mineList.some((c) => c.id === courseId),
      `HTTP ${mine.status} 我的课程=${brief(mineList.map((c) => `${c.code}:${c.myRole}`))}`);
    const relist = await student.request('GET', '/api/v1/courses');
    const entry = (Array.isArray(relist.data) ? relist.data : []).find((c) => c.id === courseId);
    check('#181', '课程列表 myRole 非空', Boolean(entry?.myRole), `myRole=${entry?.myRole ?? 'null'}`);
  });

  // #182：悬赏 API。注意领域规则：只有课程教师/助教/管理员能发起（BountyService
  // 校验 managesCourse），积分范围 10–500（BountyController @Min(10)），
  // 同一问题同时只允许一个进行中的悬赏。故用教师账号、最小积分 10、期限 1 天；
  // 重复运行时若开放问题都已有进行中悬赏，改为校验既有悬赏（见文件头注释）。
  await section('#182', '悬赏发起与积分校验', async () => {
    const teacher = new Client();
    const login = await teacher.login(ACCOUNTS.teacher);
    check('#182', `教师 ${ACCOUNTS.teacher} 登录`, login.status === 200, `HTTP ${login.status} role=${login.data?.role}`);
    const list = await teacher.request('GET', '/api/v1/questions?page=1&size=20');
    const questions = Array.isArray(list.data?.items) ? list.data.items : [];
    const open = questions.filter((q) => !q.accepted);
    check('#182', '存在未采纳的开放问题', list.status === 200 && open.length > 0,
      `HTTP ${list.status} 开放问题=${open.length}`);
    if (!open.length) return;

    // 先验过小积分被拒（@Valid 在进 Service 前拦截，无副作用，与既有悬赏无关）。
    const tooSmall = await teacher.request('POST', `/api/v1/questions/${open[0].id}/bounty`, { points: 5, days: 7 });
    check('#182', '过小积分（5 < 10）被拒', tooSmall.status === 400,
      `HTTP ${tooSmall.status} code=${tooSmall.data?.code} detail=${tooSmall.data?.detail}`);

    let target = null;
    let existing = null;
    for (const q of open) {
      const latest = await teacher.request('GET', `/api/v1/questions/${q.id}/bounty`);
      if (latest.status === 200 && latest.data?.status === 'OPEN') existing ??= { q, bounty: latest.data };
      else if (!target) target = q;
    }
    if (target) {
      const created = await teacher.request('POST', `/api/v1/questions/${target.id}/bounty`, { points: 10, days: 1 });
      check('#182', '合法积分（10）发起悬赏成功', created.status === 201 && typeof created.data?.id === 'number',
        `HTTP ${created.status} bountyId=${created.data?.id} questionId=${target.id}`);
      const latest = await teacher.request('GET', `/api/v1/questions/${target.id}/bounty`);
      check('#182', '悬赏状态为 OPEN', latest.status === 200 && latest.data?.status === 'OPEN' && latest.data?.points === 10,
        `HTTP ${latest.status} status=${latest.data?.status} points=${latest.data?.points} expiresAt=${latest.data?.expiresAt}`);
    } else {
      check('#182', '开放问题已有进行中悬赏（重复运行幂等）', Boolean(existing),
        existing ? `questionId=${existing.q.id} bountyId=${existing.bounty.id} points=${existing.bounty.points}` : '无可用问题');
    }
  });

  // #183：权限边界。管理员接口 /api/v1/admin/** 在 SecurityConfig 要求 ADMIN；
  // 教师侧无专用接口，用「我的课程 myRole=TEACHER + 课程成员表」验证教师身份，
  // 并确认教师同样打不开管理员接口（最小权限）。
  await section('#183', '教师/管理员权限边界', async () => {
    const asStudent = await student.request('GET', '/api/v1/admin/users?verified=true&page=1&size=20');
    check('#183', '学生访问管理员用户列表被拒', asStudent.status === 403,
      `HTTP ${asStudent.status} code=${asStudent.data?.code}`);

    const admin = new Client();
    const adminLogin = await admin.login(ACCOUNTS.admin);
    check('#183', `管理员 ${ACCOUNTS.admin} 登录`, adminLogin.status === 200,
      `HTTP ${adminLogin.status} role=${adminLogin.data?.role}`);
    const users = await admin.request('GET', '/api/v1/admin/users?verified=true&page=1&size=50');
    const items = Array.isArray(users.data?.items) ? users.data.items : [];
    check('#183', '管理员可列出已认证用户', users.status === 200 && items.some((u) => u.role === 'STUDENT'),
      `HTTP ${users.status} total=${users.data?.total} 示例=${brief(items.slice(0, 3).map((u) => `${u.displayName}:${u.role}`))}`);

    const teacher = new Client();
    await teacher.login(ACCOUNTS.teacher);
    const mine = await teacher.request('GET', '/api/v1/courses/mine');
    const taught = (Array.isArray(mine.data) ? mine.data : []).find((c) => c.myRole === 'TEACHER');
    check('#183', '教师的课程 myRole=TEACHER', mine.status === 200 && Boolean(taught),
      `HTTP ${mine.status} 课程=${brief((Array.isArray(mine.data) ? mine.data : []).map((c) => `${c.code}:${c.myRole}`))}`);
    if (taught) {
      const members = await teacher.request('GET', `/api/v1/courses/${taught.id}/members`);
      const memberList = Array.isArray(members.data) ? members.data : [];
      check('#183', '课程成员表含教师与学生', members.status === 200
        && memberList.some((m) => m.role === 'TEACHER') && memberList.some((m) => m.role === 'STUDENT'),
      `HTTP ${members.status} 成员=${brief(memberList.map((m) => `${m.displayName}:${m.role}`))}`);
    }
    const asTeacher = await teacher.request('GET', '/api/v1/admin/users?verified=true&page=1&size=20');
    check('#183', '教师访问管理员用户列表被拒', asTeacher.status === 403, `HTTP ${asTeacher.status}`);
  });

  const failed = results.filter((r) => !r.ok);
  console.log(`\n汇总：${results.length - failed.length}/${results.length} 通过`
    + (failed.length ? `，FAIL：${failed.map((r) => `${r.issue} ${r.name}`).join('；')}` : '，全部通过'));
  process.exit(failed.length ? 1 : 0);
}

main().catch((err) => {
  console.error(`脚本异常：${err?.stack || err}`);
  process.exit(2);
});
