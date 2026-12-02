import { useEffect, useState } from 'react';
import { Table } from 'antd';
import { api } from '../api';

interface UserRow {
  id: number;
  username: string;
  displayName: string;
  role: string;
}

export default function AdminUsersPage() {
  const [data, setData] = useState<UserRow[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    // 这里假设 api 里有 adminUsers 方法，如果没有，请用 fetch 替代或等后端接口
    (api as any)
      .adminUsers?.()
      .then((res: any) => setData(res.items || res))
      .catch(() => setData([]))
      .finally(() => setLoading(false));
  }, []);

  const columns = [
    { title: '用户 ID', dataIndex: 'id', key: 'id' },
    { title: '登录名', dataIndex: 'username', key: 'username' },
    { title: '昵称', dataIndex: 'displayName', key: 'displayName' },
    { title: '角色', dataIndex: 'role', key: 'role' },
  ];

  return (
    <div className="form-page">
      <h2>用户管理（管理员后台）</h2>
      <Table
        dataSource={data}
        columns={columns}
        loading={loading}
        rowKey="id"
        scroll={{ x: 'max-content' }}
      />
    </div>
  );
}
