package com.nongda.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springaicommunity.agent.tools.SkillsTool;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Skills 技能体系：把 resources/skills/xxx/SKILL.md 注册成模型可调用的 "说明书"。
 *
 * 为什么不用 addSkillsResource(new ClassPathResource("skills"))：
 * 那个方法内部走 loadDirectory，要求传入的 Resource 能 getFile() 且必须是目录；
 * 打包成 jar 之后连 getFile() 都不可用，会直接抛
 * "RuntimeException: Path is not a directory: ...\SKILL.md"。
 *
 * 所以这里自己扫 classpath 下的 skills 子目录（只读文件内容，不碰目录），
 * 手动切出 front matter，再用三段式 addSkill(name, description, body) 逐条注册。
 *
 * 好处：jar 内外都能跑；启动日志能看到加载了几个技能、正文多长；
 * 缺 name / 缺 description / 正文为空会在启动时直接报错，而不是等到问答时才莫名不灵。
 */
@Configuration
public class SkillConfig {

    private static final Logger log = LoggerFactory.getLogger(SkillConfig.class);

    /**
     * 技能文件位置：一个技能一个子目录，文件名必须是大写的 SKILL.md。
     * 注意别把这段路径原样写进 javadoc —— 路径里的星号加斜杠会提前闭合注释块。
     */
    private static final String PATTERN = "classpath*:skills/*/SKILL.md";

    private static final Pattern NAME = Pattern.compile("(?m)^name:\\s*(.+?)\\s*$");
    private static final Pattern DESC = Pattern.compile("(?m)^description:\\s*(.+?)\\s*$");

    @Bean
    public ToolCallback skillsTool() throws IOException {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources(PATTERN);

        // 故意让启动失败而不是静默跳过：技能消失比启动失败难排查得多
        if (files.length == 0) {
            throw new IllegalStateException(
                    "没有扫到任何 SKILL.md。检查：1) 路径是否为 src/main/resources/skills/技能名/SKILL.md；"
                            + "2) 文件名是否为全大写 SKILL.md；3) pom 的 resources 是否把 .md 过滤掉了");
        }

        SkillsTool.Builder builder = SkillsTool.builder();
        for (Resource r : files) {
            SkillFile s = parse(String.valueOf(r.getFilename()), r.getContentAsString(StandardCharsets.UTF_8));
            builder.addSkill(s.name(), s.description(), s.body());
            log.info("已加载技能：{}（正文 {} 字，触发描述 {} 字）",
                    s.name(), s.body().length(), s.description().length());
        }
        return builder.build();
    }

    /**
     * 切分 SKILL.md：开头 --- 与下一个 --- 之间是 front matter，剩下的是正文。
     * 只支持单行 name / description —— 换来的是不依赖任何 yaml 库、jar 内外都能跑。
     */
    private static SkillFile parse(String fileName, String raw) {
        String text = raw.replace("\r\n", "\n").replace("\uFEFF", "");
        if (!text.startsWith("---")) {
            throw new IllegalStateException(fileName + " 缺少 front matter：文件必须以 --- 开头");
        }
        int firstLineEnd = text.indexOf('\n');
        int frontEnd = text.indexOf("\n---", firstLineEnd);
        if (firstLineEnd < 0 || frontEnd < 0) {
            throw new IllegalStateException(fileName + " 的 front matter 没有闭合（缺少第二个 ---）");
        }

        String front = text.substring(firstLineEnd + 1, frontEnd);
        int bodyStart = text.indexOf('\n', frontEnd + 1);
        String body = bodyStart < 0 ? "" : text.substring(bodyStart + 1).trim();

        String name = grab(NAME, front, fileName, "name");
        String desc = grab(DESC, front, fileName, "description");
        if (body.isEmpty()) {
            throw new IllegalStateException(fileName + " 正文为空：技能正文才是模型看的作业指导书");
        }
        return new SkillFile(name, desc, body);
    }

    private static String grab(Pattern p, String front, String fileName, String field) {
        Matcher m = p.matcher(front);
        if (!m.find() || m.group(1).isBlank()) {
            throw new IllegalStateException(fileName + " 的 front matter 缺少 " + field + " 字段");
        }
        return m.group(1).trim();
    }

    private record SkillFile(String name, String description, String body) {
    }
}
