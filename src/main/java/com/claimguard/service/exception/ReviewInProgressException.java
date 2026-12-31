package com.claimguard.service.exception;

public class ReviewInProgressException extends RuntimeException {
    public ReviewInProgressException() {
        super("这张单据正在智能审核中，请稍后刷新查看结果。");
    }
}
