package dev.leadlens.collection.internal.jobsuche;

/** Jobsuche refused, answered something unusable, or cannot search this region. The run records it as FAILED. */
class JobsucheException extends RuntimeException {

    JobsucheException(String message) {
        super(message);
    }
}
