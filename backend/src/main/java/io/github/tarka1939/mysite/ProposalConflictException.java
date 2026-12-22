package io.github.tarka1939.mysite;

/**
 * The admin decided on a proposal that cannot be decided any more (#356): someone or something
 * already did, or the content it was written against has changed. Answers 409, with nothing written.
 */
public class ProposalConflictException extends RuntimeException {

    public ProposalConflictException(String message) {
        super(message);
    }
}
