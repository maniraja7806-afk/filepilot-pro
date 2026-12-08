package com.filepilot.exceptions;

public class VaultException extends FilePilotException {
    public VaultException(String message) {
        super(message);
    }

    public VaultException(String message, Throwable cause) {
        super(message, cause);
    }
}
