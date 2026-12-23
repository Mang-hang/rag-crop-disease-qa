package com.nongda.tool;

import org.json.JSONArray;
import org.json.JSONObject;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 本地农业数据工具：产区表 / 收购价 / 产业资讯。
 *
 * 为什么行情不做 HTTP 调用：这类数据没有稳定、免费、可商用的公开接口
 * （惠农网、一亩田要商务合作，地方农业局给的是 PDF）。
 * 所以这一层先用本地采集表。关键不在数据真假，而在接口形状：
 * marketPrice(product, region, spec) 这个签名以后换成真实数据源时一个字都不用改，
 * SKILL.md 里的流程也不用改 —— 技能与数据源解耦。
 *
 * 价格必须带四要素（规格、地区、日期、来源）+ 免责声明：
 * 缺日期 → 三天后还在被引用；缺地区 → 山西的价套到陕西；缺规格 → 75# 和统货差一半；
 * 缺免责 → 用户当成交易依据。这是幻觉的另一种形态：系统给了脱离语境的数字，模型如实转述。
 */
@Component
public class AgriDataTools {

    /** 山西特色农产品产区表。adcode 用于衔接 geocode / weather。 */
    private record Zone(String product, String region, String adcode, String harvest, String note) {
    }

    private static final Map<String, Zone> ZONES = new LinkedHashMap<>();

    static {
        put(new Zone("玉露香梨", "山西省临汾市隰县", "141031", "9—10 月", "黄土高原昼夜温差大，果肉细脆"));
        put(new Zone("临猗苹果", "山西省运城市临猗县", "140821", "9—11 月", "红富士为主，海拔高、着色好"));
        put(new Zone("万荣苹果", "山西省运城市万荣县", "140822", "9—11 月", "与临猗同属运城果区"));
        put(new Zone("吉县苹果", "山西省临汾市吉县", "141028", "9—11 月", "壶口周边，山地果园"));
        put(new Zone("大同黄花", "山西省大同市云州区", "140215", "6—8 月", "火山群富硒土壤，干制为主"));
        put(new Zone("沁州黄小米", "山西省长治市沁县", "140430", "9—10 月", "传统贡米产区，丘陵旱作"));
        put(new Zone("汾州核桃", "山西省吕梁市汾阳市", "141182", "9—10 月", "丘陵坡地，坚果加工集中"));
        put(new Zone("清徐葡萄", "山西省太原市清徐县", "140121", "8—10 月", "龙眼葡萄为主，鲜食与酿造兼用"));
        put(new Zone("平遥长山药", "山西省晋中市平遥县", "140728", "10—11 月", "沙壤土栽培，耐储运"));
        put(new Zone("太谷壶瓶枣", "山西省晋中市太谷区", "140703", "9—10 月", "鲜食与制干兼用"));
    }

    private static void put(Zone z) {
        ZONES.put(z.product(), z);
    }

    /** 收购价：price_range 已经是带单位的完整区间，避免模型再算一遍算错。 */
    private record Quote(String product, String priceRange, String unit, String spec,
                         String trend, String date, String source) {
    }

    private static final Map<String, Quote> QUOTES = new LinkedHashMap<>();

    static {
        quote(new Quote("玉露香梨", "3.2 ~ 4.0", "元/斤", "单果 250g 以上精选果",
                "近两周小幅上涨，去年同期 3.5 元/斤", "2026-11-09", "本地采集（示例）"));
        quote(new Quote("临猗苹果", "2.8 ~ 3.4", "元/斤", "红富士 75# 以上统货",
                "近两周持平，去年同期 3.1 元/斤", "2026-11-09", "本地采集（示例）"));
        quote(new Quote("万荣苹果", "2.6 ~ 3.2", "元/斤", "红富士 75# 以上统货",
                "与临猗基本同价，略低 0.2 元/斤", "2026-11-09", "本地采集（示例）"));
        quote(new Quote("吉县苹果", "3.0 ~ 3.6", "元/斤", "红富士 80# 以上",
                "山地果溢价明显，走货偏快", "2026-11-09", "本地采集（示例）"));
        quote(new Quote("大同黄花", "18 ~ 26", "元/斤", "干制一级（含水率 ≤ 12%）",
                "新货集中上市后回落，去年同期 24 元/斤", "2026-11-09", "本地采集（示例）"));
        quote(new Quote("沁州黄小米", "6.5 ~ 9.0", "元/斤", "一级净米，真空包装",
                "礼盒装溢价高，散装走量为主", "2026-11-09", "本地采集（示例）"));
        quote(new Quote("汾州核桃", "12 ~ 16", "元/斤", "统货，出仁率 45% 以上",
                "与去年基本持平", "2026-11-09", "本地采集（示例）"));
        quote(new Quote("清徐葡萄", "4.0 ~ 6.5", "元/斤", "龙眼葡萄，鲜食统货",
                "已过集中上市期，尾期货源偏紧", "2026-11-09", "本地采集（示例）"));
        quote(new Quote("平遥长山药", "5.0 ~ 7.5", "元/斤", "条长 60cm 以上无分叉",
                "入库保鲜货为主，价格稳", "2026-11-09", "本地采集（示例）"));
        quote(new Quote("太谷壶瓶枣", "6.0 ~ 9.0", "元/斤", "鲜食统货",
                "鲜枣季基本结束，转干枣交易", "2026-11-09", "本地采集（示例）"));
    }

    private static void quote(Quote q) {
        QUOTES.put(q.product(), q);
    }

    /** 产业资讯：只给标题、日期、摘要、来源，不让模型自由发挥。 */
    private record News(String title, String date, String summary, String source) {
    }

    private static final Map<String, List<News>> NEWS = new LinkedHashMap<>();

    static {
        NEWS.put("苹果", List.of(
                new News("运城果区晚熟富士采收进入尾声", "2026-11-08",
                        "临猗、万荣两地冷库入库量同比增加约一成，果农惜售情绪较浓。", "山西农业农村厅（示例）"),
                new News("苹果期货主力合约小幅走高", "2026-11-07",
                        "受入库进度偏快影响，贸易商挺价意愿增强。", "行业资讯（示例）"),
                new News("老旧果园改造补贴申报启动", "2026-11-05",
                        "运城市对连片 50 亩以上老果园改造给予每亩 800 元补贴。", "运城市农业农村局（示例）")));
        NEWS.put("梨", List.of(
                new News("隰县玉露香梨产销对接会举行", "2026-11-06",
                        "现场签约意向订单 1.2 万吨，主要销往京津冀与粤港澳。", "临汾市农业农村局（示例）"),
                new News("玉露香梨冷链仓储扩容", "2026-11-03",
                        "隰县新增两座预冷库，贮藏能力提升至 3.5 万吨。", "行业资讯（示例）")));
        NEWS.put("黄花", List.of(
                new News("大同黄花干制加工标准发布", "2026-11-04",
                        "新标准对含水率、色泽、杂质作出明确规定，引导分级收购。", "大同市农业农村局（示例）"),
                new News("黄花产业保险试点扩面", "2026-10-30",
                        "云州区将黄花种植保险覆盖范围扩大至全部脱贫户。", "行业资讯（示例）")));
        NEWS.put("小米", List.of(
                new News("沁州黄小米入选区域公用品牌名单", "2026-11-02",
                        "品牌价值评估同比提升 12%，带动订单收购价上行。", "长治市农业农村局（示例）")));
    }

    // ==================== 工具方法 ====================

    @Tool(name = "searchZone",
            description = "查询山西特色农产品的产区位置、行政区划编码(adcode)与采收期。当用户问「XX产区在哪」「哪个县产XX」「XX什么时候采收」时调用")
    public String searchZone(
            @ToolParam(description = "产品名，例如：玉露香梨、苹果、黄花、小米") String product) {
        Zone z = findZone(product);
        if (z == null) {
            return notFound(product, "产区");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("product", z.product());
        out.put("region", z.region());
        out.put("adcode", z.adcode());
        out.put("harvest", z.harvest());
        out.put("note", z.note());
        return new JSONObject(out).toString();
    }

    @Tool(name = "marketPrice",
            description = "查询农产品收购价区间。返回产品、地区、规格、价格区间、日期、来源与免责声明。当用户问「XX多少钱一斤」「XX收购价」时调用")
    public String marketPrice(
            @ToolParam(description = "产品名，例如：苹果、玉露香梨、黄花") String product,
            @ToolParam(description = "地区，可为空；为空时用该产品的默认主产区", required = false) String region,
            @ToolParam(description = "规格，可为空；如「75# 以上统货」", required = false) String spec) {
        Quote q = findQuote(product);
        if (q == null) {
            return notFound(product, "行情");
        }
        Zone z = findZone(product);
        String regionText = (region == null || region.isBlank())
                ? (z == null ? "山西主产区" : z.region())
                : region.trim();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("product", q.product());
        out.put("region", regionText);
        out.put("spec", q.spec());
        out.put("price_range", q.priceRange() + " " + q.unit());
        out.put("date", q.date());
        out.put("trend", q.trend());
        out.put("source", q.source());
        out.put("disclaimer", "参考价，实际以当地收购点当日报价为准");
        if (spec != null && !spec.isBlank() && !q.spec().contains(spec.trim())) {
            // 用户问的规格与采集规格不一致时，明确告知，避免张冠李戴
            out.put("spec_note", "已采集的是「" + q.spec() + "」，与您问的「" + spec.trim() + "」规格不同，价格仅供参考");
        }
        return new JSONObject(out).toString();
    }

    @Tool(name = "marketNews",
            description = "查询农产品产业资讯、行情动态与政策信息（返回标题、日期、摘要、来源）。当用户问「XX今年行情怎么样」「有没有XX的新闻/政策」时调用")
    public String marketNews(
            @ToolParam(description = "主题关键词，例如：苹果、梨、黄花、小米") String topic,
            @ToolParam(description = "最多返回几条，默认 3 条，最大 5", required = false) Integer limit) {
        int n = (limit == null || limit <= 0) ? 3 : Math.min(limit, 5);
        List<News> list = findNews(topic);
        if (list.isEmpty()) {
            Map<String, Object> err = new LinkedHashMap<>();
            err.put("error", "没有采集到「" + safe(topic) + "」的资讯，目前覆盖：" + String.join("、", NEWS.keySet()));
            return new JSONObject(err).toString();
        }
        JSONArray arr = new JSONArray();
        for (int i = 0; i < list.size() && i < n; i++) {
            News s = list.get(i);
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("title", s.title());
            d.put("date", s.date());
            d.put("summary", s.summary());
            d.put("source", s.source());
            arr.put(new JSONObject(d));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("topic", safe(topic));
        out.put("count", arr.length());
        out.put("items", arr);
        out.put("disclaimer", "资讯为采集摘要，具体政策以主管部门原文为准");
        return new JSONObject(out).toString();
    }

    // ==================== 私有辅助 ====================

    /** 产品名归一：先精确，再互相包含。用户常说「临猗苹果」而表里是「苹果」。 */
    private static Zone findZone(String product) {
        String p = safe(product);
        if (p.isEmpty()) {
            return null;
        }
        Zone exact = ZONES.get(p);
        if (exact != null) {
            return exact;
        }
        for (Zone z : ZONES.values()) {
            if (z.product().contains(p) || p.contains(z.product())) {
                return z;
            }
        }
        return null;
    }

    private static Quote findQuote(String product) {
        String p = safe(product);
        if (p.isEmpty()) {
            return null;
        }
        Quote exact = QUOTES.get(p);
        if (exact != null) {
            return exact;
        }
        for (Quote q : QUOTES.values()) {
            if (q.product().contains(p) || p.contains(q.product())) {
                return q;
            }
        }
        // 「红富士」「富士」这类品种说法，归到苹果
        if (p.contains("富士") || p.contains("苹果")) {
            return QUOTES.get("临猗苹果");
        }
        if (p.contains("梨")) {
            return QUOTES.get("玉露香梨");
        }
        if (p.contains("枣")) {
            return QUOTES.get("太谷壶瓶枣");
        }
        if (p.contains("核桃")) {
            return QUOTES.get("汾州核桃");
        }
        if (p.contains("葡萄")) {
            return QUOTES.get("清徐葡萄");
        }
        return null;
    }

    private static List<News> findNews(String topic) {
        String t = safe(topic);
        if (t.isEmpty()) {
            return List.of();
        }
        List<News> direct = NEWS.get(t);
        if (direct != null) {
            return direct;
        }
        List<News> out = new ArrayList<>();
        for (Map.Entry<String, List<News>> e : NEWS.entrySet()) {
            if (t.contains(e.getKey()) || e.getKey().contains(t)) {
                out.addAll(e.getValue());
            }
        }
        if (out.isEmpty() && (t.contains("富士") || t.contains("苹果"))) {
            out.addAll(NEWS.get("苹果"));
        }
        return out;
    }

    private static String notFound(String product, String kind) {
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("error", "没有采集到「" + safe(product) + "」的" + kind + "，目前覆盖："
                + String.join("、", ZONES.keySet()));
        return new JSONObject(err).toString();
    }

    private static String safe(String s) {
        return s == null ? "" : s.trim();
    }
}
