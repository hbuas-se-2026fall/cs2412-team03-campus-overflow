import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { QuestionListPage } from './QuestionListPage';
import type { QuestionSummary } from '../types';

const { questionsMock, searchMock, popularTagsMock, meMock } = vi.hoisted(() => ({
  questionsMock: vi.fn(),
  searchMock: vi.fn(),
  popularTagsMock: vi.fn(),
  meMock: vi.fn(),
}));

vi.mock('../api', () => ({
  api: {
    questions: questionsMock,
    search: searchMock,
    popularTags: popularTagsMock,
  },
}));

vi.mock('../auth', () => ({
  useAuth: () => ({
    me: meMock(),
    loading: false,
    login: vi.fn(),
    logout: vi.fn(),
    refresh: vi.fn(),
  }),
}));

const me = {
  id: 9,
  username: '2023001',
  displayName: '小明',
  email: 'ming@example.com',
  role: 'STUDENT',
  verified: false,
  courses: [],
};

const q1: QuestionSummary = {
  id: 1,
  title: '跳表为什么比平衡树好写',
  excerpt: '随机层高是怎么保证复杂度的？',
  tags: ['Java', '数据结构'],
  author: { id: 9, displayName: '小明', role: 'STUDENT', verified: false },
  score: 5,
  answerCount: 2,
  viewCount: 42,
  accepted: true,
  createdAt: '2026-12-01T08:00:00Z',
};

const q2: QuestionSummary = {
  id: 2,
  title: 'Redis 缓存击穿怎么处理',
  excerpt: '热点 key 过期瞬间大量请求打到数据库。',
  tags: ['Redis'],
  author: { id: 10, displayName: '小红', role: 'STUDENT', verified: true },
  score: 3,
  answerCount: 0,
  viewCount: 17,
  accepted: false,
  createdAt: '2026-12-02T08:00:00Z',
};

const page = (items: QuestionSummary[]) => ({
  items,
  total: items.length,
  page: 1,
  size: 20,
});

const renderPage = () =>
  render(
    <MemoryRouter>
      <QuestionListPage />
    </MemoryRouter>,
  );

describe('QuestionListPage', () => {
  beforeEach(() => {
    meMock.mockReturnValue(me);
    questionsMock.mockResolvedValue(page([q1, q2]));
    searchMock.mockResolvedValue(page([q1]));
    popularTagsMock.mockResolvedValue([
      { name: 'Java', questionCount: 3 },
      { name: 'Redis', questionCount: 1 },
    ]);
  });

  it('默认走 questions 接口渲染列表、统计、标签与热门标签', async () => {
    renderPage();

    const title = await screen.findByRole('link', { name: '跳表为什么比平衡树好写' });
    expect(title).toHaveAttribute('href', '/questions/1');
    expect(screen.getByRole('link', { name: 'Redis 缓存击穿怎么处理' })).toBeInTheDocument();
    expect(screen.getByText('随机层高是怎么保证复杂度的？')).toBeInTheDocument();
    // 已采纳的问题回答数带 accepted 样式，未采纳的不带
    expect(screen.getByText('2').closest('span')).toHaveClass('accepted');
    expect(screen.getByText('0').closest('span')).not.toHaveClass('accepted');
    expect(screen.getByText(/42 浏览/)).toBeInTheDocument();
    expect(screen.getByText(/小明 ·/)).toBeInTheDocument();

    expect(screen.getByRole('heading', { name: '热门标签' })).toBeInTheDocument();
    const aside = screen.getByRole('complementary');
    expect(within(aside).getByRole('button', { name: /Java/ })).toBeInTheDocument();
    expect(within(aside).getByRole('button', { name: /Redis/ })).toBeInTheDocument();

    expect(screen.getByRole('link', { name: '我要提问' })).toHaveAttribute('href', '/ask');
    expect(questionsMock).toHaveBeenCalledWith(1);
    expect(searchMock).not.toHaveBeenCalled();
    expect(popularTagsMock).toHaveBeenCalledTimes(1);
  });

  it('未登录时不显示「我要提问」入口', async () => {
    meMock.mockReturnValue(null);
    renderPage();

    await screen.findByRole('link', { name: '跳表为什么比平衡树好写' });
    expect(screen.queryByRole('link', { name: '我要提问' })).not.toBeInTheDocument();
  });

  it('没有问题时显示空状态', async () => {
    questionsMock.mockResolvedValue(page([]));
    renderPage();

    expect(await screen.findByText('没有匹配的问题，换个关键词试试。')).toBeInTheDocument();
  });

  it('加载中显示提示，完成后消失', async () => {
    let resolveQuestions: (value: ReturnType<typeof page>) => void = () => undefined;
    questionsMock.mockReturnValue(
      new Promise<ReturnType<typeof page>>((resolve) => {
        resolveQuestions = resolve;
      }),
    );
    renderPage();

    expect(await screen.findByText('数据加载中，请稍候...')).toBeInTheDocument();

    resolveQuestions(page([q1]));

    expect(await screen.findByRole('link', { name: '跳表为什么比平衡树好写' })).toBeInTheDocument();
    await waitFor(() =>
      expect(screen.queryByText('数据加载中，请稍候...')).not.toBeInTheDocument(),
    );
  });

  it('接口失败时显示错误与刷新重试按钮', async () => {
    questionsMock.mockRejectedValue(new Error('网络异常'));
    renderPage();

    expect(await screen.findByText('加载失败：网络异常')).toBeInTheDocument();

    const reload = vi.fn();
    const originalLocation = window.location;
    Object.defineProperty(window, 'location', {
      configurable: true,
      value: { ...originalLocation, reload },
    });
    fireEvent.click(screen.getByRole('button', { name: '刷新重试' }));
    expect(reload).toHaveBeenCalledTimes(1);
    Object.defineProperty(window, 'location', {
      configurable: true,
      value: originalLocation,
    });
  });

  it('输入关键词后走 search 接口，清空后回到默认列表', async () => {
    renderPage();
    await screen.findByRole('link', { name: 'Redis 缓存击穿怎么处理' });

    const input = screen.getByPlaceholderText('搜索问题（支持中文全文检索）');
    fireEvent.change(input, { target: { value: '跳表' } });

    await waitFor(() =>
      expect(searchMock).toHaveBeenCalledWith('跳表', {
        tag: undefined,
        sort: 'newest',
        unanswered: false,
      }),
    );
    await waitFor(() =>
      expect(screen.queryByRole('link', { name: 'Redis 缓存击穿怎么处理' })).not.toBeInTheDocument(),
    );

    fireEvent.change(input, { target: { value: '' } });
    await waitFor(() => expect(questionsMock).toHaveBeenCalledTimes(2));
    expect(await screen.findByRole('link', { name: 'Redis 缓存击穿怎么处理' })).toBeInTheDocument();
  });

  it('点击热门标签按标签筛选，清除后回到默认列表', async () => {
    renderPage();
    await screen.findByRole('link', { name: '跳表为什么比平衡树好写' });

    const aside = screen.getByRole('complementary');
    fireEvent.click(within(aside).getByRole('button', { name: /Java/ }));

    expect(await screen.findByText(/标签筛选：/)).toBeInTheDocument();
    await waitFor(() =>
      expect(searchMock).toHaveBeenCalledWith('', {
        tag: 'Java',
        sort: 'newest',
        unanswered: false,
      }),
    );

    fireEvent.click(screen.getByRole('button', { name: '清除' }));
    await waitFor(() => expect(questionsMock).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(screen.queryByText(/标签筛选：/)).not.toBeInTheDocument());
  });

  it('切换排序与仅看未回答时带上对应搜索参数', async () => {
    renderPage();
    await screen.findByRole('link', { name: '跳表为什么比平衡树好写' });

    fireEvent.change(screen.getByRole('combobox'), { target: { value: 'hot' } });
    await waitFor(() =>
      expect(searchMock).toHaveBeenCalledWith('', {
        tag: undefined,
        sort: 'hot',
        unanswered: false,
      }),
    );

    fireEvent.click(screen.getByLabelText(/仅看未回答/));
    await waitFor(() =>
      expect(searchMock).toHaveBeenCalledWith('', {
        tag: undefined,
        sort: 'hot',
        unanswered: true,
      }),
    );
  });

  it('热门标签接口失败不影响问题列表渲染', async () => {
    popularTagsMock.mockRejectedValue(new Error('boom'));
    renderPage();

    expect(await screen.findByRole('link', { name: '跳表为什么比平衡树好写' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: '热门标签' })).toBeInTheDocument();
    expect(screen.queryByText('加载失败：boom')).not.toBeInTheDocument();
  });
});
