package com.nongda.common;

/**
 * 业务异常：参数不合法、用户名重复等 "可以告诉用户" 的失败。
 * 由 GlobalExceptionHandler 转成 Result{code:500, message}，HTTP 状态码仍是 200，
 * 所以前端要靠 res.data.code !== 200 判断成功与否。
 */
public class BizException extends RuntimeException {

    public BizException(String message) {
        super(message);
    }
}
