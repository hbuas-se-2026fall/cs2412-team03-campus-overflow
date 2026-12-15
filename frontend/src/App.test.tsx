import { render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { App } from './App';
import * as authModule from './auth';

// Mock 整个 auth 上下文
vi.mock('./auth', async (importOriginal) => {
  const actual = await importOriginal<typeof import('./auth')>();
  return {
    ...actual,
    useAuth: vi.fn(),
  };
});

describe('App 路由守卫', () => {
  it('未登录时只显示登录/注册页，不渲染问题导航', () => {
    (authModule.useAuth as any).mockReturnValue({
      me: null,
      loading: false,
      login: vi.fn(),
      logout: vi.fn(),
    });

    window.history.pushState({}, '', '/questions/42');
    render(<App />);

    expect(screen.getByText('学号 / 工号')).toBeInTheDocument();
    expect(
      screen.queryByRole('link', { name: '问题' })
    ).not.toBeInTheDocument();
  });

  it('学生角色访问 /admin/users 会被拦截显示 403', () => {
    // 模拟当前登录角色是 STUDENT
    (authModule.useAuth as any).mockReturnValue({
      me: { id: 1, role: 'STUDENT', displayName: '学生' },
      loading: false,
      login: vi.fn(),
      logout: vi.fn(),
    });

    // 强制路由初始化为 admin 页面
    window.history.pushState({}, '', '/admin/users');
    render(<App />);

    // 断言出现了 403 无权限字样
    expect(screen.getByText('403 - 无访问权限')).toBeInTheDocument();
  });
});
