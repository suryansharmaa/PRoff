package com.proff.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class GitHubUserIdsTest {

    @Test
    void trimsWhitespaceAndSkipsBlankEntries() {
        assertThat(GitHubUserIds.parse(" 45 , , 87 , 45 ")).containsExactlyInAnyOrder("45", "87");
        assertThat(GitHubUserIds.parse("12345")).containsExactly("12345");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   ", " , , ", "0", "-1", "45,abc", "4 5", "045", "45.0" })
    void rejectsBlankOrNonNumericValues(String raw) {
        assertThatThrownBy(() -> GitHubUserIds.parse(raw))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = { "   " })
    void parseOptionalAllowsUnsetOrBlankForOpenMode(String raw) {
        assertThat(GitHubUserIds.parseOptional(raw)).isEmpty();
    }

    @Test
    void parseOptionalValidatesNonBlankValues() {
        assertThat(GitHubUserIds.parseOptional(" 45 , , 87 ")).containsExactlyInAnyOrder("45", "87");
        assertThatThrownBy(() -> GitHubUserIds.parseOptional(" , , "))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GitHubUserIds.parseOptional("45,bad"))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
