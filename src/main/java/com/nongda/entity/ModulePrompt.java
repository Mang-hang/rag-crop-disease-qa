package com.nongda.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 场景提示词：AI 的 "人设" 配置，改这里不用改代码。
 * module_key 与前端 MODULES[].key 一致。
 */
@Data
@TableName("module_prompt")
public class ModulePrompt {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 场景 key：free / crop / pest / farm / soil */
    private String moduleKey;

    /** 场景名（展示用） */
    private String name;

    /** 系统提示词 */
    private String systemPrompt;

    private LocalDateTime updateTime;
}
