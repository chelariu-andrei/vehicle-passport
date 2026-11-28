package com.vehiclepassport.server.shared.error;

public abstract class DomainException extends RuntimeException {

    private final ErrorKind kind;
    private final String code;

    protected DomainException(ErrorKind kind, String code, String detail) {
        this(kind, code, detail, null);
    }

    protected DomainException(ErrorKind kind, String code, String detail, Throwable cause) {
        super(detail, cause);
        this.kind = kind;
        this.code = code;
    }

    public ErrorKind kind() {
        return kind;
    }

    public String code() {
        return code;
    }
}
