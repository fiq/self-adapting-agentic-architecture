package com.dreamthought.saaa.deterministic;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TidyTextIdentityTest {
    @Test
    void tidyingMergesWhitespaceOnlyDifferences() {
        assertThat(TidyText.tidy("A \t\r\n \t\r\nB\t\n \n\n")).isEqualTo("A\n\nB");
        assertThat(TidyText.tidy("A\n")).isEqualTo(TidyText.tidy("A"));
    }

    @Test
    void meaningfulEditsStayDistinct() {
        for (String edit : java.util.List.of("A\n\nB", "A\n# intent\nB", "a\nB", "A\nC", "A\rB")) {
            assertThat(TidyText.tidy(edit)).isNotEqualTo(TidyText.tidy("A\nB"));
        }
        assertThat(TidyText.tidiedText(new byte[]{1, 0, 10})).isEmpty();
    }
}
