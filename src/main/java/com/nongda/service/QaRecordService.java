package com.nongda.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.nongda.entity.QaRecord;
import com.nongda.entity.User;
import com.nongda.mapper.QaRecordMapper;
import com.nongda.mapper.UserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 问答台账业务逻辑：写记录（任务二）、后台分页 / 详情 / 统计（任务四）、
 * 给 AI 查库工具用的文本查询（任务五、六）。
 *
 * 关键约定：写台账失败不能影响主流程 —— 日志本身出错只打 warn，绝不让用户的问答跟着失败。
 */
@Service
public class QaRecordService {

    private static final Logger log = LoggerFactory.getLogger(QaRecordService.class);

    /** 问题 / 回答截断长度，防止明细过大 */
    private static final int MAX_QUESTION = 500;
    private static final int MAX_ANSWER = 5000;

    private final QaRecordMapper qaRecordMapper;
    private final UserMapper userMapper;

    public QaRecordService(QaRecordMapper qaRecordMapper, UserMapper userMapper) {
        this.qaRecordMapper = qaRecordMapper;
        this.userMapper = userMapper;
    }

    // =====================================================================
    // 一、写：每次问答一条
    // =====================================================================

    /**
     * 通用留痕入口：成功 / 失败 / 用户中途停止都走它。
     *
     * @param userId    当前登录用户
     * @param module    场景 key
     * @param type      chat / identify / ocr
     * @param question  提问内容（图片类传文件名）
     * @param answer    回答内容
     * @param imageUrl  上传图片的相对路径，文字类查询传 null
     * @param success   是否成功
     * @param errorMsg  失败原因，成功传 null
     */
    public void record(Long userId, String module, String type,
                       String question, String answer, String imageUrl,
                       boolean success, String errorMsg) {
        try {
            QaRecord entity = new QaRecord();
            entity.setUserId(userId);
            entity.setModule(module);
            entity.setType(type);
            entity.setQuestion(truncate(question, MAX_QUESTION));
            entity.setAnswer(truncate(answer, MAX_ANSWER));
            entity.setImageUrl(imageUrl);
            entity.setSuccess(success);
            entity.setErrorMsg(truncate(errorMsg, 500));
            // create_time 不赋值：表上有 DEFAULT CURRENT_TIMESTAMP，让数据库自己填，
            // 避免应用服务器和数据库时钟不一致导致时间差 8 小时。
            qaRecordMapper.insert(entity);
        } catch (Exception e) {
            log.warn("写问答台账失败: {}", e.getMessage());
        }
    }

    /** 成功问答的简写（讲义里的 save 方法） */
    public void save(Long userId, String module, String question, String imageUrl, String answer) {
        record(userId, module, "chat", question, answer, imageUrl, true, null);
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    // =====================================================================
    // 二、后台读：分页 + 详情 + 统计（任务四）
    // =====================================================================

    /**
     * 后台分页查询问答历史。
     * module / keyword / userId 都是 "传了才加这个条件"，不传就是查全部。
     */
    public Map<String, Object> page(int page, int size, String module, String keyword, Long userId) {
        Page<QaRecord> pager = new Page<>(page, size);

        var query = Wrappers.<QaRecord>lambdaQuery()
                .eq(module != null && !module.isBlank(), QaRecord::getModule, module)
                .like(keyword != null && !keyword.isBlank(), QaRecord::getQuestion, keyword)
                .eq(userId != null, QaRecord::getUserId, userId)
                .orderByDesc(QaRecord::getId);

        Page<QaRecord> result = qaRecordMapper.selectPage(pager, query);
        // 列表要显示 "谁问的"，t_qa_record 只有 user_id，批量补一次用户名
        fillUsernames(result.getRecords());

        Map<String, Object> data = new HashMap<>();
        data.put("total", result.getTotal());
        data.put("records", result.getRecords());
        return data;
    }

    /** 后台看单条详情：answer 原文给前端，由前端 marked 渲染成富文本 */
    public QaRecord detail(Long id) {
        QaRecord record = qaRecordMapper.selectById(id);
        if (record != null) {
            fillUsernames(List.of(record));
        }
        return record;
    }

    /** 后台首页的统计卡片 + 两张分布图，一次查齐，别让前端发五个请求 */
    public Map<String, Object> stats() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("total", qaRecordMapper.selectCount(null));   // 累计问答条数
        data.put("today", qaRecordMapper.countToday());        // 今天
        data.put("imageCount", qaRecordMapper.countImage());   // 图片提问条数
        data.put("byDay", qaRecordMapper.countByDay(7));       // 最近 7 天趋势
        data.put("byModule", qaRecordMapper.countByModule());  // 模块分布
        data.put("topUsers", topUsersWithName(10));            // 活跃用户 Top10
        return data;
    }

    /**
     * 一次查一批 user_id 的登录名，回填到实体的 username 字段。
     * 一页 10 条若一条条查就是 10 次查询（N+1），这里 1 次批量查完再在内存里对齐。
     */
    private void fillUsernames(List<QaRecord> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        Set<Long> ids = records.stream()
                .map(QaRecord::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return;
        }
        Map<Long, String> nameMap = userMapper.selectList(
                        Wrappers.<User>lambdaQuery().in(User::getId, ids))
                .stream()
                .collect(Collectors.toMap(User::getId, User::getUsername));
        records.forEach(r -> r.setUsername(nameMap.get(r.getUserId())));
    }

    /** 活跃用户 Top N：把 user_id 换成用户名，前端直接显示 */
    private List<Map<String, Object>> topUsersWithName(int limit) {
        List<Map<String, Object>> rows = qaRecordMapper.topUsers(limit);
        if (rows.isEmpty()) {
            return rows;
        }
        Set<Long> ids = rows.stream()
                .map(r -> ((Number) r.get("user_id")).longValue())
                .collect(Collectors.toSet());
        Map<Long, String> nameMap = userMapper.selectList(
                        Wrappers.<User>lambdaQuery().in(User::getId, ids))
                .stream()
                .collect(Collectors.toMap(User::getId, User::getUsername));

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Long uid = ((Number) row.get("user_id")).longValue();
            Map<String, Object> item = new HashMap<>();
            item.put("userId", uid);
            item.put("username", nameMap.getOrDefault(uid, "用户" + uid));
            item.put("count", row.get("cnt"));
            result.add(item);
        }
        return result;
    }

    // =====================================================================
    // 三、给 AI 的 "查库工具" 用（Function Calling）：任务五、六
    // 返回 String 而不是 List<Map>：工具返回值会原样塞回给大模型当参考资料，
    // 提前拼成一行一条的可读文本，模型不用再翻译 JSON。
    // =====================================================================

    /**
     * 任务五：查某个用户自己的问答历史（工具 queryMyHistory 的数据来源）。
     * 只按 user_id 过滤 —— 用户只能看到自己的，权限在 SQL 层面就锁死了。
     */
    public String myHistoryText(Long userId, int limit) {
        List<QaRecord> list = qaRecordMapper.selectList(Wrappers.<QaRecord>lambdaQuery()
                .eq(QaRecord::getUserId, userId)
                .orderByDesc(QaRecord::getId)
                .last("LIMIT " + limit));

        if (list.isEmpty()) {
            return "该用户还没有任何问答记录。";
        }

        StringBuilder sb = new StringBuilder("最近 " + list.size() + " 条问答记录（从新到旧）：\n");
        int i = 1;
        for (QaRecord r : list) {
            sb.append(i++)
                    .append(". ").append(formatTime(r.getCreateTime()))
                    .append(" [").append(r.getModule()).append("]")
                    .append(" 问：").append(abbreviate(r.getQuestion(), 50))
                    .append("；答：").append(abbreviate(r.getAnswer(), 80))
                    .append('\n');
        }
        return sb.toString();
    }

    /**
     * 任务六：今天全平台的问答概览（工具 queryTodayOverview 的数据来源）。
     * 只给管理员用 —— 谁能调它由 QaTools 里的角色校验把守，这里只管查。
     */
    public String todayOverviewText() {
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        List<QaRecord> list = qaRecordMapper.selectList(Wrappers.<QaRecord>lambdaQuery()
                .ge(QaRecord::getCreateTime, todayStart)
                .orderByDesc(QaRecord::getId)
                .last("LIMIT 50"));

        if (list.isEmpty()) {
            return "今天暂时还没有人提问。";
        }

        fillUsernames(list);
        // 同一个 user_id 只数一次
        long userCount = list.stream().map(QaRecord::getUserId).collect(Collectors.toSet()).size();

        StringBuilder sb = new StringBuilder("今天共 " + list.size() + " 次提问，来自 " + userCount
                + " 个用户，最近的问题如下：\n");
        int i = 1;
        for (QaRecord r : list) {
            sb.append(i++)
                    .append(". ").append(r.getUsername() == null ? "用户" + r.getUserId() : r.getUsername())
                    .append("（").append(formatTime(r.getCreateTime())).append("）")
                    .append(" [").append(r.getModule()).append("]")
                    .append(" 问：").append(abbreviate(r.getQuestion(), 40))
                    .append('\n');
        }
        return sb.toString();
    }

    /**
     * 任务六：按关键词搜索全平台的问答记录（工具 searchRecords 的数据来源）。
     * 同样只给管理员用。
     */
    public String searchText(String keyword, int limit) {
        String kw = keyword == null ? "" : keyword.trim();
        List<QaRecord> list = qaRecordMapper.selectList(Wrappers.<QaRecord>lambdaQuery()
                .like(QaRecord::getQuestion, kw)
                .orderByDesc(QaRecord::getId)
                .last("LIMIT " + limit));

        if (list.isEmpty()) {
            return "没有找到和「" + kw + "」相关的问答记录。";
        }

        fillUsernames(list);
        StringBuilder sb = new StringBuilder("找到 " + list.size() + " 条和「" + kw + "」相关的记录：\n");
        int i = 1;
        for (QaRecord r : list) {
            sb.append(i++)
                    .append(". ").append(r.getUsername() == null ? "用户" + r.getUserId() : r.getUsername())
                    .append("（").append(formatTime(r.getCreateTime())).append("）")
                    .append(" [").append(r.getModule()).append("]")
                    .append(" 问：").append(abbreviate(r.getQuestion(), 50))
                    .append('\n');
        }
        return sb.toString();
    }

    /** 时间格式化：null 安全，统一 yyyy-MM-dd HH:mm */
    private static String formatTime(LocalDateTime time) {
        return time == null ? "时间未知" : time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    /** 把过长的文本截短：模型不需要全文，够理解上下文就行，也省 token */
    private static String abbreviate(String s, int max) {
        if (s == null || s.isBlank()) {
            return "（无）";
        }
        String oneLine = s.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= max ? oneLine : oneLine.substring(0, max) + "…";
    }
}
