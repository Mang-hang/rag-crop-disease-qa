package com.nongda.tool;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 高德地图三件套：地理编码 / 天气 / 周边检索。
 *
 * 四个设计决定：
 *   1. 用 JDK 自带 HttpClient，不用 RestTemplate —— 不跟 Spring 版本绑死（Spring 7 里 RestTemplate 已进维护模式）；
 *   2. 连接超时 3s、读超时 5s —— 高德挂了不能把整个问答拖到 30 秒；
 *   3. 所有异常在方法内吞掉，返回 {"error": ...} —— 抛异常会中断工具调用链，用户看到 500 而不是"天气暂时查不到"；
 *   4. 只挑必要字段重新拼 JSON —— 高德原始响应 3~5KB，全塞给模型既费 token 又有噪声。
 *
 * key 留空也能启动：三个工具返回"未配置"，本地数据工具不受影响。
 */
@Component
public class GdMapTools {

    private static final Logger log = LoggerFactory.getLogger(GdMapTools.class);

    private static final String HOST = "https://restapi.amap.com/v3";

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    private static final String NO_KEY = "{\"error\":\"未配置高德 key：请在 application.yml 里填写 app.amap.key（必须是 Web 服务类型的 key）\"}";

    private final String key;

    public GdMapTools(@Value("${app.amap.key:}") String key) {
        this.key = key == null ? "" : key.trim();
    }

    /**
     * 地址 → 行政区划编码 + 经纬度。天气和周边检索都依赖它，是高德接口链的第一环。
     */
    @Tool(name = "geocode",
            description = "把中文地址解析成行政区划编码(adcode)和经纬度坐标。查天气、查周边设施之前必须先调用它，因为天气接口只认 6 位 adcode，不认县名")
    public String geocode(
            @ToolParam(description = "完整中文地址，例如：山西省临汾市隰县") String address) {
        if (key.isEmpty()) {
            return NO_KEY;
        }
        try {
            JSONObject resp = get("/geocode/geo?address=" + enc(address));
            if (!ok(resp)) {
                return err(resp, "地址解析失败");
            }
            JSONArray arr = resp.optJSONArray("geocodes");
            if (arr == null || arr.isEmpty()) {
                return "{\"error\":\"没有解析到该地址，请补充到县级，例如：山西省临汾市隰县\"}";
            }
            JSONObject g = arr.getJSONObject(0);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("province", g.optString("province"));
            out.put("city", g.optString("city"));
            out.put("district", g.optString("district"));
            out.put("adcode", g.optString("adcode"));
            out.put("location", g.optString("location"));
            out.put("level", g.optString("level"));
            return new JSONObject(out).toString();
        } catch (Exception e) {
            log.warn("geocode 调用失败：{}", e.toString());
            return "{\"error\":\"高德地理编码暂时不可用：" + esc(e.getMessage()) + "\"}";
        }
    }

    /**
     * 按 adcode 查实况与未来三天预报。
     * 返回里只保留决定"能不能打药"的 5 个字段：天气、温度、湿度、风向风力、日期。
     */
    @Tool(name = "weather",
            description = "按 adcode 查询产地实况天气与未来三天预报。adcode 必须先通过 geocode 获取，不能直接传县名（传县名会返回空数组）")
    public String weather(
            @ToolParam(description = "6 位行政区划编码，例如隰县是 141031") String adcode) {
        if (key.isEmpty()) {
            return NO_KEY;
        }
        String city = adcode == null ? "" : adcode.trim();
        if (!city.matches("\\d{6}")) {
            return "{\"error\":\"adcode 必须是 6 位数字，请先用 geocode 把地址解析成 adcode\"}";
        }
        try {
            JSONObject resp = get("/weather/weatherInfo?city=" + city + "&extensions=all");
            if (!ok(resp)) {
                return err(resp, "天气查询失败");
            }

            Map<String, Object> out = new LinkedHashMap<>();
            out.put("adcode", city);

            JSONArray lives = resp.optJSONArray("lives");
            if (lives != null && !lives.isEmpty()) {
                JSONObject live = lives.getJSONObject(0);
                Map<String, Object> l = new LinkedHashMap<>();
                l.put("city", live.optString("city"));
                l.put("weather", live.optString("weather"));
                l.put("temperature", live.optString("temperature"));
                l.put("humidity", live.optString("humidity"));
                l.put("winddirection", live.optString("winddirection"));
                l.put("windpower", live.optString("windpower"));
                l.put("reporttime", live.optString("reporttime"));
                out.put("live", l);
            }

            JSONArray forecasts = resp.optJSONArray("forecasts");
            if (forecasts != null && !forecasts.isEmpty()) {
                JSONArray casts = forecasts.getJSONObject(0).optJSONArray("casts");
                JSONArray list = new JSONArray();
                if (casts != null) {
                    for (int i = 0; i < casts.length() && i < 3; i++) {
                        JSONObject c = casts.getJSONObject(i);
                        Map<String, Object> d = new LinkedHashMap<>();
                        d.put("date", c.optString("date"));
                        d.put("dayweather", c.optString("dayweather"));
                        d.put("nightweather", c.optString("nightweather"));
                        d.put("daytemp", c.optString("daytemp"));
                        d.put("nighttemp", c.optString("nighttemp"));
                        d.put("daywind", c.optString("daywind"));
                        d.put("daypower", c.optString("daypower"));
                        list.put(new JSONObject(d));
                    }
                }
                out.put("forecast", list);
            }

            if (!out.containsKey("live") && !out.containsKey("forecast")) {
                return "{\"error\":\"该 adcode 没有天气数据，请确认是否为区县级编码\"}";
            }
            return new JSONObject(out).toString();
        } catch (Exception e) {
            log.warn("weather 调用失败：{}", e.toString());
            return "{\"error\":\"高德天气暂时不可用：" + esc(e.getMessage()) + "\"}";
        }
    }

    /**
     * 按经纬度查周边 POI（合作社、农资店、农技站）。
     * location 必须是 geocode 返回的 "经度,纬度" 原样传进来。
     */
    @Tool(name = "searchPoi",
            description = "按经纬度检索周边 POI（合作社、农资店、农技站、收购点等）。location 必须是 geocode 返回的经纬度原样传入")
    public String searchPoi(
            @ToolParam(description = "经纬度，格式 经度,纬度，例如 110.94,36.69（geocode 返回的 location 原样传）") String location,
            @ToolParam(description = "检索关键词，例如：农资、合作社、农技站、收购点", required = false) String keywords) {
        if (key.isEmpty()) {
            return NO_KEY;
        }
        String loc = location == null ? "" : location.trim();
        if (!loc.matches("-?\\d+(\\.\\d+)?,-?\\d+(\\.\\d+)?")) {
            return "{\"error\":\"location 格式不对，必须是 geocode 返回的『经度,纬度』\"}";
        }
        String kw = (keywords == null || keywords.isBlank()) ? "农资" : keywords.trim();
        try {
            JSONObject resp = get("/place/around?location=" + enc(loc) + "&keywords=" + enc(kw)
                    + "&radius=5000&offset=5&page=1");
            if (!ok(resp)) {
                return err(resp, "周边检索失败");
            }
            JSONArray pois = resp.optJSONArray("pois");
            JSONArray list = new JSONArray();
            if (pois != null) {
                for (int i = 0; i < pois.length() && i < 5; i++) {
                    JSONObject p = pois.getJSONObject(i);
                    Map<String, Object> d = new LinkedHashMap<>();
                    d.put("name", p.optString("name"));
                    d.put("address", p.optString("address"));
                    d.put("distance_m", p.optString("distance"));
                    d.put("type", p.optString("type"));
                    list.put(new JSONObject(d));
                }
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("location", loc);
            out.put("keywords", kw);
            out.put("radius_m", 5000);
            out.put("count", list.length());
            out.put("pois", list);
            return new JSONObject(out).toString();
        } catch (Exception e) {
            log.warn("searchPoi 调用失败：{}", e.toString());
            return "{\"error\":\"高德周边检索暂时不可用：" + esc(e.getMessage()) + "\"}";
        }
    }

    // ==================== 私有辅助 ====================

    private JSONObject get(String pathAndQuery) throws Exception {
        String url = HOST + pathAndQuery + "&key=" + key;
        HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new JSONObject(resp.body());
    }

    /** 高德的成功标志是字符串 "1" */
    private static boolean ok(JSONObject resp) {
        return "1".equals(resp.optString("status"));
    }

    private static String err(JSONObject resp, String fallback) {
        String info = resp.optString("info", "");
        String code = resp.optString("infocode", "");
        if (info.isBlank()) {
            info = fallback;
        }
        return "{\"error\":\"" + esc(info) + "\",\"infocode\":\"" + esc(code) + "\"}";
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    /** 极简转义：只处理会破坏 JSON 字符串的字符 */
    private static String esc(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }
}
