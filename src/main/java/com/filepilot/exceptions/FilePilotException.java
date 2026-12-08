package com.filepilot.exceptions;

public class FilePilotException extends RuntimeException {
    public FilePilotException(String message) {
        super(message);
    }

    public FilePilotException(String message, Throwable cause) {
        super(message, cause);
    }
}
