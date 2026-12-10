package com.campusoverflow.qa.infrastructure.render;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * 内容渲染器的 XSS 防线回归（QS-07）。
 * 断言的是「危险内容不会以可执行形式出现在输出里」，而不是逐字比对 HTML 片段，
 * 这样 commonmark/sanitizer 升级导致的白名单等价变化不会误报。
 */
class CommonmarkContentRendererTest {

    private final CommonmarkContentRenderer renderer = new CommonmarkContentRenderer();

    @Test
    void blankInputProducesEmptyOutput() {
        assertThat(renderer.toSafeHtml(null)).isEmpty();
        assertThat(renderer.toSafeHtml("")).isEmpty();
        assertThat(renderer.toSafeHtml("   \n\t ")).isEmpty();
        assertThat(renderer.toPlainText(null, 10)).isEmpty();
    }

    @Test
    void rendersBasicMarkdown() {
        String html = renderer.toSafeHtml("**加粗** 与 `code`");
        assertThat(html).contains("<strong>").contains("<code>");
        assertThat(renderer.toPlainText("# 标题\n\n正文", 100)).isEqualTo("标题 正文");
    }

    @Test
    void stripsScriptAndEventHandlerPayloads() {
        String html = renderer.toSafeHtml("<script>alert('x')</script>\n\n<img src=x onerror=alert(1)>\n\n"
                + "<a href=\"javascript:alert(1)\">click</a>");
        // escapeHtml(true) 会把原始 HTML 转成实体文本，所以断言"不存在可执行的标签/属性"，
        // 而不是断言字面量 onerror 不出现（它以 &lt;img ...&gt; 文本形式出现是安全的）。
        assertThat(html).doesNotContain("<script");
        assertThat(html).doesNotContain("<img");
        assertThat(html).doesNotContain("<a href=\"javascript");
        assertThat(html).doesNotContainIgnoringCase("href=\"javascript:");
        // 危险内容被当作纯文本展示，说明转义生效
        assertThat(html).contains("&lt;script&gt;");
    }

    @Test
    void stripsDangerousUrlSchemesInLinks() {
        String html = renderer.toSafeHtml("[a](javascript:alert(1)) [b](data:text/html,<script>alert(1)</script>)");
        // 链接必须被生成，但协议不能是可执行的 javascript:/data:（其余部分可能被 URL 编码，故只查协议前缀）
        assertThat(html).doesNotContain("<script");
        assertThat(html).doesNotContainIgnoringCase("href=\"javascript:");
        assertThat(html).doesNotContainIgnoringCase("href=\"data:");
    }

    @Test
    void keepsCodeBlockLanguageHintOnlyForSafeValues() {
        String html = renderer.toSafeHtml("```java\nint a = 1;\n```");
        assertThat(html).contains("language-java");
        // 语言标记里塞引号/尖括号不应变成属性注入
        String injected = renderer.toSafeHtml("```java\"onmouseover=\"alert(1)\ncode\n```");
        assertThat(injected).doesNotContainIgnoringCase("onmouseover");
    }

    @Test
    void rendersTablesExtension() {
        String html = renderer.toSafeHtml("| a | b |\n|---|---|\n| 1 | 2 |");
        assertThat(html).contains("<table");
        assertThat(html).contains("<td>1</td>");
    }

    @Test
    void plainTextCollapsesWhitespaceAndTruncatesByCodePoint() {
        assertThat(renderer.toPlainText("a\n\n\nb    c", 100)).isEqualTo("a b c");
        assertThat(renderer.toPlainText("abcdefghij", 4)).isEqualTo("abcd…");
        assertThat(renderer.toPlainText("abcd", 4)).isEqualTo("abcd");
    }

    @Test
    void plainTextTruncationDoesNotSplitSurrogatePairs() {
        // 4 个 emoji，每个占 2 个 char；按 code point 截断不应产生半个代理对
        String emoji = "\uD83D\uDE00\uD83D\uDE01\uD83D\uDE02\uD83D\uDE03";
        String text = renderer.toPlainText(emoji, 2);
        assertThat(text).isEqualTo("\uD83D\uDE00\uD83D\uDE01…");
        assertThat(text.codePointCount(0, text.length())).isEqualTo(3); // 2 emoji + 省略号
    }

@Test
    void plainTextNullIsEmpty() {
        assertThat(renderer.toPlainText(null, 10)).isEmpty();
    }

@Test
    void plainTextWithinLimitIsNotTruncated() {
        assertThat(renderer.toPlainText("短文本", 10)).isEqualTo("短文本");
    }
}
