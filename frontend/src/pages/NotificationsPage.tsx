import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api } from '../api';
import type { Notification } from '../types';

export function NotificationsPage() {
  const [items, setItems] = useState<Notification[]>([]);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  const load = () =>
    api
      .notifications()
      .then((p) => {
        setItems(p.items);
        setError('');
      })
      .catch((e: Error) => setError(e.message || '通知加载失败'))
      .finally(() => setLoading(false));
  useEffect(() => {
    load();
  }, []);

  return (
    <div className="form-page">
      <h1>通知</h1>
      <button
        onClick={() => api.readAll().then(load).catch((e: Error) => setError(e.message))}
      >
        全部标记为已读
      </button>
      {/* 加载失败必须与「确实没有通知」区分开，否则用户会以为消息被清空了 */}
      {error && (
        <p className="error" role="alert">
          加载失败：{error}
        </p>
      )}
      <ul className="plain">
        {items.map((n) => (
          <li key={n.id} className={n.read ? 'muted' : ''}>
            {n.link && n.link.trim() !== '' ? (
              <Link to={n.link}>{n.title}</Link>
            ) : (
              <span style={{ color: 'var(--fg)' }}>
                {n.title} (该通知无跳转目标)
              </span>
            )}
            <span className="muted">
              {' '}
              · {new Date(n.createdAt).toLocaleString('zh-CN')}
            </span>
          </li>
        ))}
        {items.length === 0 && !error && !loading && (
          <li className="muted">暂时没有通知。</li>
        )}
      </ul>
    </div>
  );
}
