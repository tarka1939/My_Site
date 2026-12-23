package io.github.tarka1939.mysite.curator;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.tarka1939.mysite.project.LinkDto;

class KnownAddressesTest {

    private static final KnownAddresses KNOWN = new KnownAddresses("https://github.com/someone/tool",
        "See https://example.community/manual. Or [wiki](https://example.org/A_(b)), http://plain.example/x, "
            + "https://example.org/a/../b",
        "[mail](mailto:me@example.invalid) and http://old.example/page");

    @ParameterizedTest
    @ValueSource(strings = {
        "https://github.com/someone/tool", "https://github.com/Someone/Tool/issues",
        "https://example.community/manual", "http://old.example/page"})
    void known(String url) {
        assertThat(KNOWN.areAll(List.of(new LinkDto("a", url)))).isTrue();
        assertThat(KNOWN.areAllIn("Read [a](" + url + "), or " + url + ".")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "https://github.com/someone/tool-evil", "https://github.com/someone/tool/../../evil/x",
        "https://github.com/someone/tool/%2e%2E/x", "https://github.com/someone/tool/..%2fx",
        "https://github.com/someone/tool/..", "https://github.com/someone/tool/..\\x",
        "https://example.co", "https://example.community", "https://example.org/a/../b",
        "http://plain.example/x", "javascript:alert(1)", "//evil.example", "/\\evil.example"})
    void unknown(String url) {
        assertThat(KNOWN.areAll(List.of(new LinkDto("a", url)))).isFalse();
        assertThat(KNOWN.areAllIn("Read [a](" + url + ")")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "No links // here.", "[a](/projects/0f-1), [b](/), [c](#top)", "[wiki](https://example.org/A_(b))",
        "[mail](mailto:me@example.invalid)", "a list [x] and (y)"})
    void allowedText(String markdown) {
        assertThat(KNOWN.areAllIn(markdown)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "https://evil.example", "<https://evil.example>", "www.evil.example", "[a][b]\n\n[b]: https://evil.example",
        "[a](&#104;ttps:&#47;&#47;evil.example)", "[a](https:\\/\\/evil.example)", "[a](docs/A.md)",
        "[a](\n<https://evil.example>)", "<a href='https://evil.example'>x</a>"})
    void refusedText(String markdown) {
        assertThat(KNOWN.areAllIn(markdown)).isFalse();
    }
}
