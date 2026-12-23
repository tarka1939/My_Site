package io.github.tarka1939.mysite;

/** A content proposal that names no target, two targets, or changes nothing (#356). Answers 400. */
public class InvalidProposalException extends RuntimeException {

    private final String field;

    public InvalidProposalException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
