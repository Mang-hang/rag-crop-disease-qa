package com.nongda.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理：兜底把异常转成统一 Result 返回，避免前端收到 HTML 错误页
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 业务异常：参数不合法、用户名重复等，只回提示，不打堆栈 */
    @ExceptionHandler(BizException.class)
    public Result<Void> handleBiz(BizException e) {
        return Result.error(e.getMessage());
    }

    /** 上传超限：在进 Controller 之前就抛了，必须单独写，否则只会说 "系统繁忙" */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public Result<Void> handleUploadSize(MaxUploadSizeExceededException e) {
        return Result.error("图片太大了，请上传 10MB 以内的照片");
    }

    /** 访问不存在的路径（例如直接访问后端端口上的页面） */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<Void> handleNoResource(NoResourceFoundException e) {
        return Result.error(404, "接口或资源不存在：" + e.getResourcePath());
    }

    /**
     * 客户端主动断开（用户点了 "停止生成"，或直接关了页面）。
     * 流式接口里这是常态不是错误：半截回答已在 doOnCancel 里落库，
     * 这里只静默吞掉，避免喷 "Connection reset by peer" 大堆栈、
     * 也避免全局处理器试图往已断开的 text/event-stream 里写 JSON 报二次错。
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleClientDisconnect(AsyncRequestNotUsableException e) {
        log.debug("客户端断开连接（停止生成/关闭页面），忽略: {}", e.getMessage());
    }

    /** 请求方法不匹配（例如用浏览器地址栏 GET 一个 POST 接口） */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public Result<Void> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return Result.error(405, "该接口只支持 " + e.getSupportedHttpMethods() + "，当前为 " + e.getMethod());
    }

    /** 业务异常：注册用户名重复、登录密码错误等 */
    @ExceptionHandler(RuntimeException.class)
    public Result<Void> handleRuntime(RuntimeException e) {
        return Result.error(e.getMessage());
    }

    /** 兜底：没预料到的异常才打堆栈，前端只看到一句人话 */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleException(Exception e) {
        log.error("未处理异常", e);
        return Result.error("系统繁忙，请稍后再试");
    }
}
