package com.nongda.tool;

import com.nongda.entity.User;
import com.nongda.mapper.UserMapper;
import com.nongda.service.QaRecordService;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/**
 * 管理员专用工具：全平台概览与搜索。
 *
 * 与普通工具的差别有两点：
 *   1. 挂载方式 —— AiController 只给 admin 挂这组工具，普通用户的模型根本"不知道"它存在。
 *      挂给所有人再在方法里拒绝，会多一轮往返，还暴露了系统能力；
 *   2. 校验方式 —— 这里不信 ToolContext 里的 role，而是拿 userId 现查数据库。
 *      裁剪是第一道防线（防体验和暴露），查库是第二道（防判断失误），两道都要有。
 */
@Component
public class AdminQaTools {

    private final QaRecordService qaRecordService;
    private final UserMapper userMapper;

    public AdminQaTools(QaRecordService qaRecordService, UserMapper userMapper) {
        this.qaRecordService = qaRecordService;
        this.userMapper = userMapper;
    }

    @Tool(name = "queryTodayOverview",
            description = "查询今天全平台的问答统计：总共多少次提问、多少个用户、每人问了什么。仅管理员可用")
    public String queryTodayOverview(ToolContext toolContext) {
        String denied = checkAdmin(toolContext);
        if (denied != null) {
            return denied;
        }
        return qaRecordService.todayOverviewText();
    }

    @Tool(name = "searchRecords",
            description = "按关键词搜索全平台所有用户的问答记录（匹配问题的文字）。仅管理员可用")
    public String searchRecords(
            @ToolParam(description = "搜索关键词，比如：番茄、施肥") String keyword,
            ToolContext toolContext) {
        String denied = checkAdmin(toolContext);
        if (denied != null) {
            return denied;
        }
        return qaRecordService.searchText(keyword, 20);
    }

    /**
     * 现查库校验：是 admin 返回 null（继续干活），否则返回一句给模型看的拒绝文本。
     * 返回文本而不是抛异常：模型拿到"无权限"会礼貌告知用户，日志里也不会出现报错堆栈。
     */
    private String checkAdmin(ToolContext toolContext) {
        Object uid = toolContext == null ? null : toolContext.getContext().get("userId");
        if (!(uid instanceof Long userId)) {
            return "无权限：查询全平台问答记录的功能仅管理员可用。";
        }
        User user = userMapper.selectById(userId);
        if (user == null || !"admin".equals(user.getRole())) {
            return "无权限：查询全平台问答记录的功能仅管理员可用。";
        }
        return null;
    }
}
