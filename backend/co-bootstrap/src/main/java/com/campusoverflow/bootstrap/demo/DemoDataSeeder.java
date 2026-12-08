package com.campusoverflow.bootstrap.demo;

import com.campusoverflow.identity.api.IdentityApi;
import com.campusoverflow.identity.application.AdminUserService;
import com.campusoverflow.identity.application.CourseService;
import com.campusoverflow.identity.application.CreateCourseCommand;
import com.campusoverflow.identity.application.CreateStaffCommand;
import com.campusoverflow.identity.application.RegisterUserCommand;
import com.campusoverflow.identity.application.UserRegistrationService;
import com.campusoverflow.identity.domain.CourseRole;
import com.campusoverflow.qa.application.command.AnswerCommandService;
import com.campusoverflow.qa.application.command.CommentService;
import com.campusoverflow.qa.application.command.PostCommentCommand;
import com.campusoverflow.qa.application.command.PostQuestionCommand;
import com.campusoverflow.qa.application.command.QuestionCommandService;
import com.campusoverflow.qa.application.command.VoteService;
import com.campusoverflow.qa.domain.TargetType;
import com.campusoverflow.reputation.application.BountyService;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * 演示数据（仅 demo profile 生效）：一门课、6 个账号、20 个问题、5 个标签，
 * 覆盖提问→回答→投票→认证→采纳→评论→悬赏全链路。
 *
 * <p>规模是答辩要求的一部分（D6：≥20 个问题 / 5 个标签 / 3 类账号），
 * 因此这里的问题数、标签集合、提问角色都被 {@code DemoDataSeederTest} 用断言钉住，
 * 删改任意一条都会让测试红，避免有人“顺手精简”把演示规模缩回去。
 *
 * <p>课堂演示与验收时可直接登录查看效果；所有账号密码均为 {@value #PASSWORD}。
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements ApplicationRunner {

    public static final String PASSWORD = "Campus2026";

    /** 演示固定使用的 5 个标签；测试断言库里恰好只有这 5 个。 */
    public static final List<String> TAGS = List.of("数据结构", "算法", "数据库", "Java", "Redis");

    /** 演示问题总数；测试断言等于该值。 */
    public static final int QUESTION_COUNT = 20;

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);

    private final IdentityApi identity;
    private final UserRegistrationService registration;
    private final AdminUserService admins;
    private final CourseService courses;
    private final QuestionCommandService questions;
    private final AnswerCommandService answers;
    private final VoteService votes;
    private final CommentService comments;
    private final BountyService bounties;

    public DemoDataSeeder(IdentityApi identity, UserRegistrationService registration, AdminUserService admins,
                          CourseService courses, QuestionCommandService questions, AnswerCommandService answers,
                          VoteService votes, CommentService comments, BountyService bounties) {
        this.identity = identity;
        this.registration = registration;
        this.admins = admins;
        this.courses = courses;
        this.questions = questions;
        this.answers = answers;
        this.votes = votes;
        this.comments = comments;
        this.bounties = bounties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (identity.findByDisplayName("系统管理员").isPresent()) {
            log.info("演示数据已存在，跳过初始化");
            return;
        }
        Actor system = new Actor(0L, "system", Role.ADMIN); // 引导用虚拟主体，仅用于创建第一个管理员

        long adminId = admins.createStaff(system, new CreateStaffCommand("admin01", "系统管理员",
                "admin@campus.edu.cn", PASSWORD, Role.ADMIN, "信息中心"));
        Actor admin = new Actor(adminId, "系统管理员", Role.ADMIN);

        long teacherId = admins.createStaff(admin, new CreateStaffCommand("T2001", "王老师", "wang@campus.edu.cn",
                PASSWORD, Role.TEACHER, "计算机工程学院"));
        long taId = admins.createStaff(admin, new CreateStaffCommand("TA3001", "李助教", "li@campus.edu.cn",
                PASSWORD, Role.TA, "计算机工程学院"));
        Actor teacher = new Actor(teacherId, "王老师", Role.TEACHER);
        Actor ta = new Actor(taId, "李助教", Role.TA);

        long mingId = registration.register(new RegisterUserCommand("2023001", "小明", "ming@campus.edu.cn",
                PASSWORD, "计算机工程学院", "计科2301"));
        long hongId = registration.register(new RegisterUserCommand("2023002", "小红", "hong@campus.edu.cn",
                PASSWORD, "计算机工程学院", "计科2301"));
        long gangId = registration.register(new RegisterUserCommand("2023003", "小刚", "gang@campus.edu.cn",
                PASSWORD, "计算机工程学院", "计科2302"));
        Actor ming = new Actor(mingId, "小明", Role.STUDENT);
        Actor hong = new Actor(hongId, "小红", Role.STUDENT);
        Actor gang = new Actor(gangId, "小刚", Role.STUDENT);
        List.of(mingId, hongId, gangId).forEach(id -> admins.verify(admin, id));

        long courseId = courses.create(teacher, new CreateCourseCommand("CS2001", "数据结构", "2026-秋"));
        courses.join(ta, courseId);
        courses.assignRole(teacher, courseId, taId, CourseRole.TA);
        List.of(ming, hong, gang).forEach(s -> courses.join(s, courseId));

        // ---- 1. 红黑树（完整链路：双回答 + 投票 + 认证 + 采纳 + 评论）----
        long q1 = questions.post(ming, new PostQuestionCommand(courseId, "红黑树插入新节点后为什么必须旋转？",
                """
                课上讲到红黑树插入后要做变色和旋转，我理解变色是为了维持“红节点不能相邻”，
                但是为什么某些情况下仅靠变色不够、一定要旋转？有没有一个直观的解释方式？

                ```java
                void insertFixup(Node z) { /* ... */ }
                ```
                """, List.of("数据结构", "算法")));

        long a1 = answers.submit(hong, q1, """
                关键在于**黑高**这个不变量：变色只能在局部交换红黑属性，不能改变某条路径上的黑节点个数分布；
                当“父节点与叔节点”颜色不同（叔节点为黑）时，单纯变色会破坏黑高平衡，只能通过旋转把子树结构改成
                可以合法变色的形态。可以这样记：**叔红变色、叔黑旋转**。
                """);
        answers.submit(teacher, q1, """
                补充一个动手的办法：用 5、3、7、1、2 这个序列手工插入一遍，
                在每一步画出树并标注黑高，你会看到第 5 个元素插入时不旋转必然出现两个相邻红节点。
                """);
        votes.cast(gang, TargetType.ANSWER, a1, 1);
        votes.cast(ming, TargetType.ANSWER, a1, 1);
        votes.cast(gang, TargetType.QUESTION, q1, 1);
        answers.endorse(teacher, a1);
        answers.accept(ming, q1, a1);
        comments.post(gang, new PostCommentCommand(TargetType.ANSWER, a1, null,
                "@小红 “叔红变色、叔黑旋转”这个口诀太好记了，谢谢！"));

        // ---- 2. Spring 事务（教师悬赏）----
        long q2 = questions.post(gang, new PostQuestionCommand(courseId,
                "Spring Boot 中 @Transactional 为什么在同类方法调用时会失效？",
                """
                我在 Service 里写了 `public void a() { b(); }`，其中 `b()` 上标了 `@Transactional`，
                但是抛异常后数据并没有回滚。换成从另一个 Bean 调用 `b()` 就正常了，这是为什么？
                """, List.of("Java")));
        bounties.open(teacher, q2, 50, 7);

        long a2 = answers.submit(ta, q2, """
                因为 `@Transactional` 是**基于代理**实现的：`a()` 内部调 `b()` 走的是 `this.b()`，
                绕过了代理对象，自然不会开启事务。三种常见解法：注入自身代理、`AopContext.currentProxy()`、
                或者把 `b()` 拆到另一个 Bean（推荐，职责也更清晰）。
                """);
        votes.cast(hong, TargetType.ANSWER, a2, 1);
        votes.cast(ming, TargetType.ANSWER, a2, 1);
        answers.accept(gang, q2, a2);

        // ---- 3. MySQL ngram ----
        long q3 = questions.post(hong, new PostQuestionCommand(courseId,
                "MySQL 的 ngram 全文索引是如何支持中文检索的？",
                """
                默认的全文索引按空格分词，对中文几乎无效。课程项目里用到了 `WITH PARSER ngram`，
                想知道它的分词粒度 `ngram_token_size` 如何影响检索效果和索引体积？
                """, List.of("数据库")));
        answers.submit(ming, q3, """
                ngram 会把中文按固定长度切分成连续子串，`ngram_token_size=2` 时“数据库”被切成
                “数据”“据库”两个 token。粒度越小召回越高但索引越大；粒度越大越精确但可能漏召回。
                查询时也要注意用 `MATCH ... AGAINST` 而不是 `LIKE`。
                """);

        // ---- 4~20. 覆盖 5 个标签与 4 类角色的其余问题 ----
        ask(courseId, ming, "为什么 HashMap 扩容时容量必须是 2 的幂？",
                "看到源码里 `n - 1 & hash` 代替取模，为什么要求容量是 2 的幂？换成别的数会怎样？", "数据结构", "Java");
        ask(courseId, gang, "快速排序最坏情况退化成 O(n²)，工程上怎么规避？",
                "随机 pivot、三数取中、小区间切插入排序，这几种手段分别解决什么问题？", "算法");
        ask(courseId, hong, "缓存击穿、穿透、雪崩三者的区别和应对？",
                "面试常被问到这三个词，它们分别对应什么场景？布隆过滤器、互斥锁、随机过期时间各治哪个？", "Redis");
        ask(courseId, ming, "数据库里乐观锁和悲观锁应该怎么选？",
                "`SELECT ... FOR UPDATE` 和版本号自增，分别在什么并发量、什么冲突概率下更合适？", "数据库");
        ask(courseId, gang, "Spring 的三级缓存到底解决了什么循环依赖？",
                "为什么构造器注入的循环依赖解决不了，而 setter 注入可以？", "Java");
        ask(courseId, hong, "并查集加了路径压缩之后，为什么复杂度接近常数？",
                "按秩合并 + 路径压缩的摊还复杂度到底是 O(α(n)) 还是 O(log n)？", "数据结构", "算法");
        ask(courseId, ming, "Redis 分布式锁为什么一定要设过期时间？",
                "如果持锁进程崩溃，没有过期时间会发生什么？过期时间设太短又有什么问题？", "Redis");
        ask(courseId, ta, "索引为什么选 B+ 树而不是 B 树或哈希表？",
                "从磁盘 IO、范围查询、等值查询三个角度比较一下这三种结构。", "数据库", "数据结构");
        ask(courseId, hong, "Java 的 volatile 能保证原子性吗？",
                "`i++` 加 volatile 为什么仍然不安全？它到底保证了哪两件事？", "Java");
        ask(courseId, ming, "动态规划的状态转移方程该怎么一步步推出来？",
                "以最长递增子序列为例，怎么从暴力递归推到记忆化，再推到自底向上？", "算法");
        ask(courseId, gang, "缓存和数据库的一致性有哪些常见方案？",
                "先删缓存再更新库、先更新库再删缓存、延迟双删，各自的失败场景是什么？", "Redis", "数据库");
        ask(courseId, hong, "线程池的核心参数应该怎么配置？",
                "核心线程数、最大线程数、队列长度、拒绝策略，IO 密集和 CPU 密集的配法有什么不同？", "Java");
        ask(courseId, ming, "为什么 Redis 单线程还能这么快？",
                "单线程指的是哪部分？IO 多路复用和内存操作在其中起了多大作用？", "Redis");
        ask(courseId, gang, "实际项目里要不要严格遵守数据库三范式？",
                "什么时候应该反范式冗余字段？冗余之后一致性怎么保证？", "数据库");
        long q18 = ask(courseId, hong, "堆排序和快速排序分别适合什么场景？",
                "两者平均都是 O(n log n)，为什么工程里快排用得更多，而堆排序常用于 Top-K？", "算法", "数据结构");
        ask(courseId, ming, "JVM 的垃圾回收器应该怎么选？",
                "G1、ZGC、Parallel 各自适合什么堆大小和停顿要求？课程项目该怎么选？", "Java");
        long q20 = ask(courseId, teacher, "课程项目的写接口如何保证幂等？",
                "学生提交答案、点赞这类接口，前端重试或用户连点都可能重复提交，后端一般怎么设计幂等键？",
                "数据库", "Java");
        bounties.open(teacher, q18, 30, 5);

        long a20 = answers.submit(gang, q20, """
                常见做法是客户端生成 `Idempotency-Key`，服务端用唯一索引落一张幂等表，
                先插入（冲突即视为重复）再执行业务；也可以对“用户 + 目标 + 动作”建唯一约束，
                让数据库兜底。要点是：**幂等判断和业务写入必须在同一个事务里**。
                """);
        votes.cast(ming, TargetType.ANSWER, a20, 1);
        votes.cast(hong, TargetType.ANSWER, a20, 1);
        answers.endorse(teacher, a20);
        answers.accept(teacher, q20, a20);
        comments.post(ming, new PostCommentCommand(TargetType.ANSWER, a20, null,
                "唯一索引兜底这一点很实用，比在应用层判断可靠多了。"));

        long a3 = answers.submit(teacher, q3, """
                补充一个坑：`ngram_token_size` 是建索引时生效的，改了要重建索引，
                否则新旧索引的分词粒度不一致，检索结果会莫名其妙。
                """);
        answers.endorse(teacher, a3);

        log.info("演示数据初始化完成：{} 个问题 / {} 个标签，管理员 admin01、教师 T2001、助教 TA3001、学生 2023001-2023003，密码 {}",
                QUESTION_COUNT, TAGS.size(), PASSWORD);
    }

    /** 以指定角色发一个演示问题并返回 id，减少 20 条数据重复的样板代码。 */
    private long ask(long courseId, Actor asker, String title, String body, String... tags) {
        return questions.post(asker, new PostQuestionCommand(courseId, title, body, List.of(tags)));
    }
}
