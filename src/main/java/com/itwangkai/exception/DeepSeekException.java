package com.itwangkai.exception;

/** DeepSeek 大模型调用异常。 */
public class DeepSeekException extends RuntimeException {
    public DeepSeekException(String message) {
        super(message);
    }

    public DeepSeekException(String message, Throwable cause) {
        super(message, cause);
    }
}
