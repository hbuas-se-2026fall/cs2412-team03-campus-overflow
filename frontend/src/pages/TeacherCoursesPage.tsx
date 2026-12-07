import { useEffect, useState } from 'react';
import { Table } from 'antd';
import { api } from '../api';

interface CourseRow {
  id: number;
  code: string;
  name: string;
  term: string;
}

export default function TeacherCoursesPage() {
  const [data, setData] = useState<CourseRow[]>([]);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    // 教师可以直接复用 myCourses 接口获取自己教的课程
    api
      .myCourses()
      .then((res: any) => setData(res.items || res))
      .catch(() => setData([]))
      .finally(() => setLoading(false));
  }, []);

  const columns = [
    { title: '课程代码', dataIndex: 'code', key: 'code' },
    { title: '课程名称', dataIndex: 'name', key: 'name' },
    { title: '学期', dataIndex: 'term', key: 'term' },
  ];

  return (
    <div className="form-page">
      <h2>我的课程成员（教师后台）</h2>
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
