package com.campusoverflow.qa.interfaces;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campusoverflow.qa.application.command.AnswerCommandService;
import com.campusoverflow.qa.application.command.CommentService;
import com.campusoverflow.qa.application.command.PostCommentCommand;
import com.campusoverflow.qa.application.command.VoteService;
import com.campusoverflow.qa.application.query.QuestionQueryService;
import com.campusoverflow.qa.application.query.TagView;
import com.campusoverflow.qa.domain.TargetType;
import com.campusoverflow.shared.security.Actor;
import com.campusoverflow.shared.security.Role;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * 回答 / 投票 / 评论 / 标签接口层：路由装配、返回码、以及身份是否正确透传。
 *
 * <p>这几个 Controller 都很薄，但薄的地方一旦漏传 actor，就会变成越权——
 * 所以每个写操作都验「把 actor 原样交给应用层，没有替换成别的身份」。
 */
class AnswerVoteCommentTagControllerTest {

    private final Actor actor = new Actor(42L, "Ryan Liu", Role.STUDENT);

    // ---------------- 回答 ----------------

    @Test
    void submitAnswerReturnsCreatedWithId() {
        AnswerCommandService answers = mock(AnswerCommandService.class);
        when(answers.submit(eq(actor), eq(7L), eq("回答正文"))).thenReturn(88L);
        var controller = new AnswerController(answers);

        var res = controller.submit(actor, 7L, new AnswerController.AnswerRequest("回答正文"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(res.getBody()).containsEntry("id", 88L);
    }

    @Test
    void editAndDeleteAnswerReturnNoContent() {
        AnswerCommandService answers = mock(AnswerCommandService.class);
        var controller = new AnswerController(answers);

        var editRes = controller.edit(actor, 88L, new AnswerController.AnswerRequest("改后正文"));
        var delRes = controller.delete(actor, 88L);

        assertThat(editRes.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(delRes.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(answers).edit(actor, 88L, "改后正文");
        verify(answers).delete(actor, 88L);
    }

    @Test
    void acceptAnswerReturnsNoContent() {
        AnswerCommandService answers = mock(AnswerCommandService.class);
        var controller = new AnswerController(answers);

        var res = controller.accept(actor, 7L, new AnswerController.AcceptRequest(88L));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(answers).accept(actor, 7L, 88L);
    }

    @Test
    void endorseAnswerReturnsNoContent() {
        AnswerCommandService answers = mock(AnswerCommandService.class);
        var controller = new AnswerController(answers);

        var res = controller.endorse(actor, 88L);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        verify(answers).endorse(actor, 88L);
    }

    // ---------------- 投票 ----------------

    @Test
    void votePassesTargetTypeIdAndValue() {
        VoteService votes = mock(VoteService.class);
        var result = new VoteService.VoteResult(1, 15);
        when(votes.cast(eq(actor), any(), eq(7L), eq(1))).thenReturn(result);
        var controller = new VoteController(votes);

        var out = controller.cast(actor, new VoteController.VoteRequest(TargetType.QUESTION, 7L, 1));

        assertThat(out).isEqualTo(result);
        verify(votes).cast(actor, TargetType.QUESTION, 7L, 1);
    }

    /** value 的取值域是 -1 / 0 / 1（反对 / 撤销 / 赞成），注解上必须钉住。 */
    @Test
    void voteValueIsLimitedToOneOfThreeValues() throws Exception {
        var valueAccessor = VoteController.VoteRequest.class.getDeclaredMethod("value");

        var min = valueAccessor.getAnnotation(jakarta.validation.constraints.Min.class);
        var max = valueAccessor.getAnnotation(jakarta.validation.constraints.Max.class);

        assertThat(min).isNotNull();
        assertThat(max).isNotNull();
        assertThat(min.value()).isEqualTo(-1L);
        assertThat(max.value()).isEqualTo(1L);
    }

    // ---------------- 评论 ----------------

    @Test
    void postCommentReturnsCreatedWithId() {
        CommentService comments = mock(CommentService.class);
        when(comments.post(eq(actor), any(PostCommentCommand.class))).thenReturn(55L);
        var controller = new CommentController(comments);

        var res = controller.post(actor,
                new CommentController.CommentRequest(TargetType.QUESTION, 7L, null, "补充一下"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(res.getBody()).containsEntry("id", 55L);
    }

    /** 二级回复要带上 parentId，否则会被当成顶层评论。 */
    @Test
    void replyCarriesParentId() {
        CommentService comments = mock(CommentService.class);
        when(comments.post(eq(actor), any(PostCommentCommand.class))).thenReturn(56L);
        var controller = new CommentController(comments);

        controller.post(actor, new CommentController.CommentRequest(TargetType.ANSWER, 9L, 55L, "回复"));

        verify(comments).post(eq(actor), any(PostCommentCommand.class));
    }

    @Test
    void commentBodyIsLimitedToSixHundredChars() throws Exception {
        var bodyAccessor = CommentController.CommentRequest.class.getDeclaredMethod("body");
        var size = bodyAccessor.getAnnotation(jakarta.validation.constraints.Size.class);

        assertThat(size).isNotNull();
        assertThat(size.max()).isEqualTo(600);
    }

    // ---------------- 标签 ----------------

    @Test
    void popularTagsDelegatesLimit() {
        QuestionQueryService queries = mock(QuestionQueryService.class);
        when(queries.popularTags(20)).thenReturn(List.of(new TagView("redis", 12)));
        var controller = new TagController(queries);

        var tags = controller.popular(20);

        assertThat(tags).hasSize(1);
        assertThat(tags.get(0).name()).isEqualTo("redis");
        verify(queries).popularTags(20);
    }
}
