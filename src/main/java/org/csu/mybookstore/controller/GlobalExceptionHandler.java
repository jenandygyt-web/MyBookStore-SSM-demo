package org.csu.mybookstore.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;

import java.util.NoSuchElementException;

/**
 * 全局异常处理：控制器未自行处理的异常统一渲染 error.html。
 * 主动抛出的 ResponseStatusException 沿用原状态码；订单/条目不存在按 404、
 * 业务校验失败按 400、未预期异常按 500 处理，页面不暴露内部堆栈。
 */
@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 控制器主动抛出的状态异常：沿用原状态码与原因（如订单不属于当前用户按 404）。 */
    @ExceptionHandler(ResponseStatusException.class)
    public ModelAndView handleResponseStatus(ResponseStatusException e) {
        return errorView(e.getStatusCode(), e.getReason());
    }

    /** 订单、购物车条目等不存在：404。 */
    @ExceptionHandler(NoSuchElementException.class)
    public ModelAndView handleNotFound(NoSuchElementException e) {
        return errorView(HttpStatus.NOT_FOUND, e.getMessage());
    }

    /** 表单或业务校验失败：400。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ModelAndView handleBadRequest(IllegalArgumentException e) {
        return errorView(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    /** 兜底：未预期异常按 500 处理，日志保留堆栈。 */
    @ExceptionHandler(Exception.class)
    public ModelAndView handleUnexpected(Exception e) {
        log.error("未处理的异常", e);
        return errorView(HttpStatus.INTERNAL_SERVER_ERROR, null);
    }

    private static ModelAndView errorView(HttpStatusCode status, String message) {
        ModelAndView mav = new ModelAndView("error");
        mav.setStatus(status);
        mav.addObject("status", status.value());
        HttpStatus resolved = HttpStatus.resolve(status.value());
        mav.addObject("error", resolved == null ? "" : resolved.getReasonPhrase());
        mav.addObject("message", message);
        return mav;
    }
}
