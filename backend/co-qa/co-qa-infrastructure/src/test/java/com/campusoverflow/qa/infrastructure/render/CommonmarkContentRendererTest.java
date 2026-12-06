package com.campusoverflow.qa.infrastructure.render;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Markdown 渲染与 XSS 净化（QS-07 两道防线）的契约测试。
 * 纯函数实现，不需要 Spring 容器。
 */
class CommonmarkContentRendererTest {

    private final CommonmarkContentRenderer renderer = new CommonmarkContentRenderer();

    @Test
    void nullAndBlankMarkdownRenderAsEmptyHtml() {
        assertThat(renderer.toSafeHtml(null)).isEmpty();
        assertThat(renderer.toSafeHtml("")).isEmpty();
        assertThat(renderer.toSafeHtml("   \n  ")).isEmpty();
    }

    @Test
    void rendersBasicMarkdownToHtml() {
        String html = renderer.toSafeHtml("# 标题\n\n这是**粗体**和[链接](https://example.com)。");

        assertThat(html).contains("<h1>标题</h1>");
        assertThat(html).contains("<strong>粗体</strong>");
        assertThat(html).contains("href=\"https://example.com\"");
    }

    @Test
    void rawHtmlIsEscapedNotExecuted() {
        String html = renderer.toSafeHtml("正文 <script>alert(1)</script> 结尾");

        assertThat(html).doesNotContain("<script>");
        assertThat(html).contains("&lt;script&gt;");
    }

    @Test
    void dangerousUrlsAreSanitized() {
        String html = renderer.toSafeHtml("[点我](javascript:alert(1))");

        assertThat(html).doesNotContain("javascript:");
    }

    @Test
    void rendersGfmTable() {
        String html = renderer.toSafeHtml("| 列一 | 列二 |\n| --- | --- |\n| a | b |");

        assertThat(html).contains("<table>");
        assertThat(html).contains("<td>a</td>");
    }

    @Test
    void codeBlockKeepsLanguageClass() {
        String html = renderer.toSafeHtml("```java\nint x = 1;\n```");

        assertThat(html).contains("<pre>");
        assertThat(html).contains("language-java");
    }

    @Test
    void plainTextStripsMarkdownAndCollapsesWhitespace() {
        assertThat(renderer.toPlainText("# 标题\n\n这是**粗体**  文本", 100))
                .isEqualTo("标题 这是粗体 文本");
    }

    @Test
    void plainTextNullIsEmpty() {
        assertThat(renderer.toPlainText(null, 10)).isEmpty();
    }

    @Test
    void plainTextWithinLimitIsNotTruncated() {
        assertThat(renderer.toPlainText("短文本", 10)).isEqualTo("短文本");
    }

    @Test
    void plainTextTruncatesByCodePointWithEllipsis() {
        // 截断按码点计，emoji（代理对）不能被切成半个字符。
        String text = renderer.toPlainText("你好😀世界呀", 3);

        assertThat(text).isEqualTo("你好😀…");
    }
}
