import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import AdminUsersPage from './AdminUsersPage';
import { api } from '../api';

// Mock API
vi.mock('../api', () => ({
  api: {
    adminUsers: vi.fn(),
  },
}));

describe('AdminUsersPage', () => {
  it('管理员进入页面能看到用户列表', async () => {
    // 模拟后端返回的数据
    (api.adminUsers as any).mockResolvedValue({
      items: [
        { id: 1, username: 'admin01', displayName: '管理员', role: 'ADMIN' },
      ],
      total: 1,
    });

    render(<AdminUsersPage />);

    // findByText 自带等待效果，所以不需要 waitFor
    expect(await screen.findByText('admin01')).toBeInTheDocument();
    expect(screen.getByText('管理员')).toBeInTheDocument();
  });
});
