package com.nongda.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.nongda.common.Result;
import com.nongda.entity.QaRecord;
import com.nongda.mapper.QaRecordMapper;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 我的历史记录接口：把台账 t_qa_record 拉给前端，聊天记录刷新不再丢。
 *
 * GET /api/history?page=1&size=10&module=pest&keyword=黄叶
 *   - 只返回当前登录用户自己的记录（userId 来自拦截器）
 *   - module / keyword 都可省略；keyword 同时模糊匹配问题和回答
 *   - 不暴露 error_msg 等内部字段
 */
@RestController
@RequestMapping("/api/history")
public class HistoryController {

    private final QaRecordMapper qaRecordMapper;

    public HistoryController(QaRecordMapper qaRecordMapper) {
        this.qaRecordMapper = qaRecordMapper;
    }

    @GetMapping
    public Result<Map<String, Object>> history(@RequestAttribute("userId") Long userId,
                                               @RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "10") long size,
                                               @RequestParam(required = false) String module,
                                               @RequestParam(required = false) String keyword) {
        // 参数清洗：page 从 1 起，size 上限 50，防止一次拉几万条
        long safePage = Math.max(page, 1);
        long safeSize = Math.min(Math.max(size, 1), 50);

        LambdaQueryWrapper<QaRecord> wrapper = new LambdaQueryWrapper<QaRecord>()
                .eq(QaRecord::getUserId, userId)
                .eq(module != null && !module.isBlank(), QaRecord::getModule, module)
                .and(keyword != null && !keyword.isBlank(),
                        w -> w.like(QaRecord::getQuestion, keyword).or().like(QaRecord::getAnswer, keyword))
                .orderByDesc(QaRecord::getCreateTime);

        long total = qaRecordMapper.selectCount(wrapper);
        long offset = (safePage - 1) * safeSize;
        // offset/size 都来自上面清洗过的数字，拼进 LIMIT 安全
        List<QaRecord> records = qaRecordMapper.selectList(
                wrapper.last("LIMIT " + offset + "," + safeSize));

        Map<String, Object> data = new HashMap<>();
        data.put("records", records);
        data.put("total", total);
        data.put("page", safePage);
        data.put("size", safeSize);
        return Result.success(data);
    }
}
