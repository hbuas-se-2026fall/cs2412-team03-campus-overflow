import { useEffect, useState } from 'react';
import { Table, message } from 'antd'; // 引入 message 用于展示错误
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
    api
      .adminUsers()
      .then((res: any) => {
        // 兼容后端返回 Page 对象或者直接返回数组
        setData(res.items || res);
      })
      .catch((err) => {
        message.error('获取用户列表失败');
        console.error(err);
      })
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
