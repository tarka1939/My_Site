package io.github.tarka1939.mysite;

/**
 * The owner's rule for the site's text (CLAUDE.md, "No typographic dashes"), held in code for text a
 * model wrote. The model is asked as well, but asking is not a guarantee.
 */
public final class PlainDashes {

    private PlainDashes() {
    }

    public static String in(String text) {
        return text.replaceAll("\\h*[\\u2014\\u2015]\\h*", " - ").replaceAll("[\\u2010-\\u2013\\u2212]", "-");
    }
}
