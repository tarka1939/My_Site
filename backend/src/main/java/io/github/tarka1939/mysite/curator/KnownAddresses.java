package io.github.tarka1939.mysite.curator;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.github.tarka1939.mysite.project.LinkDto;

/**
 * The addresses a draft may use: those in the text it replaces, https ones in the README, and pages of
 * the repository. Any other is one Claude made up, or was talked into by the README.
 *
 * @param current what the site says now, which the owner has approved
 */
record KnownAddresses(String repositoryUrl, String readme, String current) {

    /** An address written out anywhere, with any scheme or none. */
    private static final Pattern WRITTEN_OUT = Pattern.compile("(?i)(?:[a-z][a-z0-9+.-]*:)?//[^\\s<>\\])\"'`|]+|\\bwww\\.[^\\s<>\\])\"'`|]+");
    /** Where a Markdown link points: {@code [a](here)}, or {@code [a]: here} on a line of its own. */
    private static final Pattern DESTINATION = Pattern.compile("\\]\\(\\s*<?([^\\s)>]+)|(?m:^\\W*\\[[^\\]]+\\]:\\s*<?([^\\s>]+))");
    /** A page of this site. Spelled out, because {@code //host} and {@code /\host} leave it. */
    private static final Pattern OWN_PAGE = Pattern.compile("(?:/[\\w-]+)+(?:#[\\w-]+)?|/|#[\\w-]+");
    /** What a browser resolves or rewrites, so that the address read is not the address opened. */
    private static final Pattern REWRITTEN = Pattern.compile("(?i)[\\\\\\s\\p{Cntrl}]|(?:/|%2f)(?:\\.|%2e){1,2}(?:[/?#]|%2f|$)");
    private static final String TRAILING_PUNCTUATION = "[.,;:!?*_]";

    boolean areAll(List<LinkDto> links) {
        return links.stream().allMatch(link -> isKnown(link.url()));
    }

    /**
     * Whether every link in this Markdown is known, or leads to a page of this site. Best effort: it
     * reads patterns and does not parse, so Markdown written to get past it can. The owner's review of
     * the raw text is the control (docs/DECISIONS.md, 2026-12-23, point 7).
     */
    boolean areAllIn(String markdown) {
        Stream<String> writtenOut = WRITTEN_OUT.matcher(markdown).results()
            .map(match -> match.group().replaceAll(TRAILING_PUNCTUATION + "+$", ""));
        Stream<String> destinations = DESTINATION.matcher(markdown).results()
            .map(match -> match.group(1) != null ? match.group(1) : match.group(2))
            .filter(destination -> !OWN_PAGE.matcher(destination).matches());
        return Stream.concat(writtenOut, destinations).allMatch(this::isKnown);
    }

    private boolean isKnown(String url) {
        if (isWholeIn(current, url)) {
            return true;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        String repository = repositoryUrl.toLowerCase(Locale.ROOT);
        return lower.startsWith("https://")
            && !REWRITTEN.matcher(url).find()
            && (lower.equals(repository) || lower.startsWith(repository + "/") || isWholeIn(readme, url));
    }

    /** Not {@code contains}: that would accept {@code https://example.co} for {@code https://example.com}. */
    private static boolean isWholeIn(String text, String url) {
        return Pattern.compile("(?<![\\w/:.-])" + Pattern.quote(url) + TRAILING_PUNCTUATION + "*(?=[\\s<>)\\]\"'`|]|$)")
            .matcher(text).find();
    }
}
