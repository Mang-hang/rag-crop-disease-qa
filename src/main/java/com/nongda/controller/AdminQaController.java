package com.nongda.controller;

import com.nongda.common.BizException;
import com.nongda.common.Result;
import com.nongda.entity.QaRecord;
import com.nongda.service.QaRecordService;
import org.springframework.web.bind.annotation.*;

/**
 * 后台：问答历史与数据统计。
 *
 * 权限不用在这里写：/api/admin/** 已经被 AdminInterceptor 拦着，
 * 进到这里说明 "已登录 且 role = admin"。Controller 只做搬运。
 */
@RestController
@RequestMapping("/api/admin/qa")
public class AdminQaController {

    private final QaRecordService qaRecordService;

    public AdminQaController(QaRecordService qaRecordService) {
        this.qaRecordService = qaRecordService;
    }

    /** 例：/api/admin/qa/page?page=1&size=10&module=pest&keyword=黄叶&userId=9 */
    @GetMapping("/page")
    public Result<?> page(@RequestParam(defaultValue = "1") int page,
                          @RequestParam(defaultValue = "10") int size,
                          @RequestParam(required = false) String module,
                          @RequestParam(required = false) String keyword,
                          @RequestParam(required = false) Long userId) {
        // 挡住恶意参数：size 传 10000 会让 MySQL 一次吐十万行、序列化时把内存顶爆
        if (size < 1 || size > 100) {
            size = 10;
        }
        if (page < 1) {
            page = 1;
        }
        return Result.success(qaRecordService.page(page, size, module, keyword, userId));
    }

    /** 详情：记录不存在就抛业务异常，前端看到 "记录不存在" 而不是空白的 200 */
    @GetMapping("/{id}")
    public Result<?> detail(@PathVariable Long id) {
        QaRecord record = qaRecordService.detail(id);
        if (record == null) {
            throw new BizException("这条问答记录不存在，可能已被删除");
        }
        return Result.success(record);
    }

    /** 统计数据：卡片 3 个数字 + 三组分组数据 */
    @GetMapping("/stats")
    public Result<?> stats() {
        return Result.success(qaRecordService.stats());
    }
}
