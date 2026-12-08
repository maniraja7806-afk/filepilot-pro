package com.filepilot.exceptions;

public class OperationCancelledException extends FilePilotException {
    public OperationCancelledException(String message) {
        super(message);
    }
}
