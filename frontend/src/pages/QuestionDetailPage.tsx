import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { Modal, Form, InputNumber, DatePicker, message } from 'antd';
import dayjs from 'dayjs';
import { api } from '../api';
import { useAuth } from '../auth';
import type { QuestionDetail } from '../types';

export function QuestionDetailPage() {
  const { id } = useParams();
  const questionId = Number(id);
  const { me } = useAuth();
  const [q, setQ] = useState<QuestionDetail | null>(null);
  const [related, setRelated] = useState<{ id: number; title: string }[]>([]);
  const [draft, setDraft] = useState('');
  // 详情加载失败（404/网络）与操作失败（投票/采纳/删除等）必须分开：
  // 前者才允许把整页换成「目标不存在」，后者只在本页做行内提示。
  const [loadError, setLoadError] = useState('');
  const [actionError, setActionError] = useState('');

  // 悬赏弹窗状态
  const [isBountyOpen, setIsBountyOpen] = useState(false);
  const [submittingBounty, setSubmittingBounty] = useState(false);
  const [bountyForm] = Form.useForm();

  const load = useCallback(() => {
    api
      .question(questionId)
      .then((d) => {
        setQ(d);
        setLoadError('');
      })
      .catch((e) => setLoadError(e.message));
  }, [questionId]);

  useEffect(() => {
    load();
    api
      .related(questionId)
      .then(setRelated)
      .catch(() => undefined);
  }, [load, questionId]);

  const act = (fn: () => Promise<unknown>) =>
    fn()
      .then(() => {
        setActionError('');
        load();
      })
      .catch((e) => setActionError(e.message));

  // 处理悬赏提交（已按 QA 要求修改为按日历天计算）
  const handleBountySubmit = async () => {
    try {
      const values = await bountyForm.validateFields();
      setSubmittingBounty(true);

      const points = values.points;
      // 按 QA 建议：用 startOf('day') 计算日历天
      const expireDays = dayjs(values.expireAt)
        .startOf('day')
        .diff(dayjs().startOf('day'), 'day');

      await api.bounty(q!.id, points, expireDays > 0 ? expireDays : 1);

      message.success('发起悬赏成功！');
      setIsBountyOpen(false);
      bountyForm.resetFields();
      load();
    } catch (err: any) {
      if (err?.errorFields) {
        // 表单校验失败，交给 Form 自己展示
      } else {
        // 悬赏提交失败只做行内/提示，不能写进 loadError，否则整页会被换掉
        message.error(err?.message || '发起悬赏失败，请重试');
      }
    } finally {
      setSubmittingBounty(false);
    }
  };

  // 1. 只有详情本身加载失败（例如 404）才整页兜底；操作失败不走这里。
  if (loadError) {
    return (
      <div
        className="form-page"
        style={{ textAlign: 'center', marginTop: '50px' }}
      >
        <h2 style={{ color: 'var(--danger)' }}>目标不存在或已被删除</h2>
        <p className="muted">
          您访问的问题/回答可能已被作者删除，或者网络异常。
        </p>
        <Link
          to="/"
          className="primary"
          style={{ display: 'inline-block', marginTop: '16px' }}
        >
          返回首页
        </Link>
      </div>
    );
  }

  if (!q) return <p className="muted">加载中…</p>;

  const canManage = q.permissions.canManage;
  // 教师/管理员可以下架违规回答；学生只能编辑/删除自己的内容。
  const canModerate = !!me && (me.role === 'TEACHER' || me.role === 'ADMIN');

  return (
    <div className="layout">
      <article>
        <div
          style={{
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
          }}
        >
          <h1>{q.title}</h1>
          <div>
            {q.permissions.canEdit && (
              <button
                style={{ marginRight: 8 }}
                onClick={() => alert('编辑功能待实现')}
              >
                编辑
              </button>
            )}
            {q.permissions.canDelete && (
              <button
                style={{ color: 'red' }}
                onClick={() => {
                  if (window.confirm('确定要删除这个问题吗？')) {
                    act(() => api.deleteQuestion(q.id));
                  }
                }}
              >
                删除
              </button>
            )}
          </div>
        </div>

        <p className="muted">
          {q.author.displayName} ·{' '}
          {new Date(q.createdAt).toLocaleString('zh-CN')} · {q.viewCount} 次浏览
          {q.course && <> · 课程 {q.course.name}</>}
        </p>

        <div className="post">
          <div className="votebox">
            <button
              disabled={!me}
              onClick={() =>
                act(() => api.vote('QUESTION', q.id, q.myVote === 1 ? 0 : 1))
              }
            >
              ▲
            </button>
            <b>{q.score}</b>
            <button
              disabled={!me}
              onClick={() =>
                act(() => api.vote('QUESTION', q.id, q.myVote === -1 ? 0 : -1))
              }
            >
              ▼
            </button>
          </div>
          <div className="body">
            <div dangerouslySetInnerHTML={{ __html: q.bodyHtml }} />
            <div className="tagrow">
              {q.tags.map((t) => (
                <span key={t} className="tag">
                  {t}
                </span>
              ))}
            </div>
            <CommentList
              comments={q.comments}
              targetType="QUESTION"
              targetId={q.id}
              onDone={load}
              canComment={!!me}
            />
            {canManage && (
              <button className="link" onClick={() => setIsBountyOpen(true)}>
                发起悬赏
              </button>
            )}
          </div>
        </div>

        <h2>{q.answerCount} 个回答</h2>
        {q.answers.map((a) => (
          <div
            className={`post ${q.acceptedAnswerId === a.id ? 'is-accepted' : ''}`}
            key={a.id}
            id={`answer-${a.id}`}
          >
            <div className="votebox">
              <button
                disabled={!me}
                onClick={() =>
                  act(() => api.vote('ANSWER', a.id, a.myVote === 1 ? 0 : 1))
                }
              >
                ▲
              </button>
              <b>{a.score}</b>
              <button
                disabled={!me}
                onClick={() =>
                  act(() => api.vote('ANSWER', a.id, a.myVote === -1 ? 0 : -1))
                }
              >
                ▼
              </button>
              {q.acceptedAnswerId === a.id && (
                <span className="check-mark" title="已采纳">
                  ✔
                </span>
              )}
            </div>
            <div className="body">
              <div dangerouslySetInnerHTML={{ __html: a.bodyHtml }} />
              <p className="muted">
                {a.author.displayName}
                {a.endorsedBy && (
                  <span className="endorsed">
                    教师认证 · {a.endorsedBy.displayName}
                  </span>
                )}
                · {new Date(a.createdAt).toLocaleString('zh-CN')}
              </p>
              <div className="actions">
                {q.permissions.canAccept && !q.acceptedAnswerId && (
                  <button onClick={() => act(() => api.accept(q.id, a.id))}>
                    采纳此回答
                  </button>
                )}
                {canModerate && !a.endorsedBy && (
                  <button onClick={() => act(() => api.endorse(a.id))}>
                    教师认证
                  </button>
                )}
                {canModerate && (
                  <button
                    style={{ color: 'red' }}
                    onClick={() => {
                      if (window.confirm('确定要下架这条回答吗？')) {
                        act(() => api.deleteAnswer(a.id));
                      }
                    }}
                  >
                    下架回答
                  </button>
                )}
              </div>
              <CommentList
                comments={a.comments}
                targetType="ANSWER"
                targetId={a.id}
                onDone={load}
                canComment={!!me}
              />
            </div>
          </div>
        ))}

        {me ? (
          <section className="answer-form">
            <h3>写回答</h3>
            <textarea
              rows={8}
              value={draft}
              onChange={(e) => setDraft(e.target.value)}
              placeholder="支持 Markdown，代码请使用 ``` 包裹"
            />
            <button
              className="primary"
              onClick={() =>
                act(async () => {
                  await api.answer(q.id, draft);
                  setDraft('');
                })
              }
            >
              提交回答
            </button>
          </section>
        ) : (
          <p className="muted">
            <Link to="/login">登录</Link>后可以回答与投票。
          </p>
        )}
        {actionError && <p className="error">{actionError}</p>}
      </article>

      <aside>
        <h3>相关问题</h3>
        <ul className="plain">
          {related.map((r) => (
            <li key={r.id}>
              <Link to={`/questions/${r.id}`}>{r.title}</Link>
            </li>
          ))}
          {related.length === 0 && <li className="muted">暂无</li>}
        </ul>
      </aside>

      <Modal
        title="发起悬赏"
        open={isBountyOpen}
        onOk={handleBountySubmit}
        onCancel={() => setIsBountyOpen(false)}
        confirmLoading={submittingBounty}
        okText="确认提交"
        cancelText="取消"
      >
        <Form
          form={bountyForm}
          layout="vertical"
          initialValues={{ points: 50 }}
        >
          <Form.Item
            name="points"
            label="悬赏积分（10–500）"
            rules={[{ required: true, message: '请输入悬赏积分' }]}
          >
            <InputNumber
              min={10}
              max={500}
              style={{ width: '100%' }}
              placeholder="请输入积分数量"
            />
          </Form.Item>
          <Form.Item
            name="expireAt"
            label="截止时间"
            rules={[{ required: true, message: '请选择截止时间' }]}
          >
            <DatePicker
              style={{ width: '100%' }}
              placeholder="请选择日期"
              disabledDate={(current) =>
                current && current < dayjs().endOf('day')
              }
            />
          </Form.Item>
        </Form>
      </Modal>
    </div>
  );
}

function CommentList({
  comments,
  targetType,
  targetId,
  onDone,
  canComment,
}: {
  comments: {
    id: number;
    author: { displayName: string };
    body: string;
    createdAt: string;
  }[];
  targetType: 'QUESTION' | 'ANSWER';
  targetId: number;
  onDone: () => void;
  canComment: boolean;
}) {
  const [text, setText] = useState('');
  const [open, setOpen] = useState(false);
  return (
    <div className="comments">
      {comments.map((c) => (
        <div className="comment" key={c.id}>
          <span>{c.body}</span>
          <span className="muted"> — {c.author.displayName}</span>
        </div>
      ))}
      {canComment &&
        (open ? (
          <div className="comment-form">
            <input
              value={text}
              onChange={(e) => setText(e.target.value)}
              placeholder="评论，可用 @昵称 提醒他人"
            />
            <button
              onClick={() =>
                api.comment(targetType, targetId, text).then(() => {
                  setText('');
                  setOpen(false);
                  onDone();
                })
              }
            >
              发表
            </button>
          </div>
        ) : (
          <button className="link" onClick={() => setOpen(true)}>
            添加评论
          </button>
        ))}
    </div>
  );
}
