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
 * 演示数据（仅 demo profile 生效）：一门课、6 个账号、20 个问题、9 类标签，
 * 覆盖提问→回答→投票→认证→采纳→评论→悬赏全链路，并满足答辩模板 D6
 * 「≥20 问题 / 5 标签 / 3 类账号」的最小数据集。
 *
 * <p>前 3 个问题带完整业务链路（回答、投票、认证、采纳、评论、悬赏），后 17 个问题分布在 9 类标签上，
 * 供列表分页、检索、推荐、排行榜等页面展示；两类问题都由应用服务写入，不绕过端口直插 SQL。
 * 课堂演示与验收时可直接登录查看效果；所有账号密码均为 {@value #PASSWORD}。
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements ApplicationRunner {

    public static final String PASSWORD = "Campus2026";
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

        long q1 = questions.post(ming, new PostQuestionCommand(courseId, "红黑树插入新节点后为什么必须旋转？",
                """
                课上讲到红黑树插入后要做变色和旋转，我理解变色是为了维持“红节点不能相邻”，
                但是为什么某些情况下仅靠变色不够、一定要旋转？有没有一个直观的解释方式？

                ```java
                void insertFixup(Node z) { /* ... */ }
                ```
                """, List.of("数据结构", "红黑树")));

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
        comments.post(gang, new PostCommentCommand(TargetType.ANSWER, a1, null, "@小红 “叔红变色、叔黑旋转”这个口诀太好记了，谢谢！"));

        long q2 = questions.post(gang, new PostQuestionCommand(courseId,
                "Spring Boot 中 @Transactional 为什么在同类方法调用时会失效？",
                """
                我在 Service 里写了 `public void a() { b(); }`，其中 `b()` 上标了 `@Transactional`，
                但是抛异常后数据并没有回滚。换成从另一个 Bean 调用 `b()` 就正常了，这是为什么？
                """, List.of("java", "spring-boot", "事务")));
        bounties.open(teacher, q2, 50, 7);

        questions.post(hong, new PostQuestionCommand(courseId, "MySQL 的 ngram 全文索引是如何支持中文检索的？",
                """
                默认的全文索引按空格分词，对中文几乎无效。课程项目里用到了 `WITH PARSER ngram`，
                想知道它的分词粒度 `ngram_token_size` 如何影响检索效果和索引体积？
                """, List.of("mysql", "全文检索")));

        breadth(teacher, ta, ming, hong, gang, courseId);

        log.info("演示数据初始化完成：管理员 admin01 / 教师 T2001 / 助教 TA3001 / 学生 2023001-2023003，"
                + "密码 {}；共 20 个问题覆盖 9 类标签", PASSWORD);
    }

    /**
     * 补 17 个 breadth 问题，使演示数据集达到 20 个问题 / 9 类标签（模板 D6 最小要求）。
     * 只做提问，不改前 3 个精编问题的回答/投票/采纳链路，避免演示主链路被稀释。
     * 作者在各角色间轮换，让排行榜、按作者筛选都能展示数据。
     */
    private void breadth(Actor teacher, Actor ta, Actor ming, Actor hong, Actor gang, long courseId) {
        List<Actor> authors = List.of(ming, hong, gang, teacher, ta);
        List<String[]> more = List.of(
                new String[]{"什么是堆排序的时间复杂度，为什么它不是稳定排序？", "算法导论作业题，想确认堆排序在最坏情况下的复杂度，以及它不稳定的原因。", "数据结构,算法"},
                new String[]{"B+ 树为什么比 B 树更适合做数据库索引？", "复习时看到 InnoDB 用 B+ 树，想理解叶子节点链表带来的范围查询优势。", "数据结构,mysql"},
                new String[]{"Spring 中 Bean 的生命周期有哪些关键回调？", "从 BeanFactory 到销毁，想知道 InitializingBean 和 @PostConstruct 的先后。", "java,spring-boot"},
                new String[]{"HashMap 扩容时为什么链表长度超过 8 才转红黑树？", "看到源码里 TREEIFY_THRESHOLD=8，想知道这个阈值为什么是 8 而不是别的值。", "java,数据结构"},
                new String[]{"@Transactional 传播行为 REQUIRES_NEW 和 NESTED 区别？", "写Service 时遇到嵌套事务回滚的问题，两个传播行为总是分不清。", "spring-boot,事务"},
                new String[]{"MVCC 在 MySQL InnoDB 里是怎么实现的？", "想了解 ReadView 和 undo log 如何配合做到一致性非锁定读。", "mysql,事务"},
                new String[]{"如何用Least Recently Used 算法手写 LFU 缓存？", "面试题，想请用 HashMap + 双向链表实现 O(1) 的思路。", "数据结构,算法"},
                new String[]{"REST 和 GraphQL 在接口契约上的主要差异是什么？", "做课程项目选型，想知道两者在版本管理和前端取数灵活度上的取舍。", "spring-boot,架构"},
                new String[]{"为什么并发场景下要用 LongAdder 而不是 AtomicLong？", "看到计数场景推荐 LongAdder，想知道分段 CAS 的适用条件。", "java,算法"},
                new String[]{"数据库事务的四种隔离级别分别解决什么问题？", "复习 ACID，想用具体的脏读/幻读例子区分 READ COMMITTED 和 REPEATABLE READ。", "mysql,事务"},
                new String[]{"什么是领域驱动设计里的聚合根和值对象？", "读 DDD 时这两个概念总是混淆，想结合订单场景理解。", "架构,java"},
                new String[]{"Docker 镜像的分层机制为什么能加速构建？", "想知道 COPY 和 RUN 各自产生的层，以及如何利用缓存。", "架构,spring-boot"},
                new String[]{"红黑树删除节点后为什么要做修复？", "插入修复理解了，删除后修复的几种情况还是理不清。", "数据结构,红黑树"},
                new String[]{"JWT 和 Session 在鉴权上的取舍是什么？", "项目里用 Cookie+Session，想知道无状态 JWT 适合什么规模。", "架构,spring-boot"},
                new String[]{"全文检索的倒排索引和 B+ 树索引有什么区别？", "同为索引结构，想理解为什么搜索场景用倒排而不是 B+ 树。", "全文检索,数据结构"},
                new String[]{"归并排序为什么适合外部排序？", "看到大文件排序用归并，想知道和快速排序在磁盘 IO 上的差别。", "数据结构,算法"},
                new String[]{"什么是幂等性，如何用唯一索引保证接口幂等？", "做订单接口时遇到重复提交，想了解数据库层的兜底做法。", "mysql,架构"}
        );
        for (int i = 0; i < more.size(); i++) {
            String[] item = more.get(i);
            List<String> tags = java.util.Arrays.stream(item[2].split(",")).toList();
            questions.post(authors.get(i % authors.size()),
                    new PostQuestionCommand(courseId, item[0], item[1], tags));
        }
    }
}
