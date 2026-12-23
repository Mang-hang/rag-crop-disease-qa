package homework.order;

import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;

/**
 * 案例 2 的订单工具集。
 * Spring AI / Function Calling 风格：
 *   - 每个 @Tool 方法对应一个独立的可被模型选择的"技能"；
 *   - description 决定模型在什么情况下选中这个方法；
 *   - 参数用 @ToolParam 标注含义，帮助模型填入正确值。
 */
public class OrderTools {

    private final OrderRepository orderRepository;

    public OrderTools(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    /**
     * 根据订单号查询订单状态与物流进度。订单号为 5 位数字。
     */
    @Tool(description = "根据 5 位数字的订单号查询订单当前状态和物流进度。"
            + "当用户问'订单 XXXXX 到哪了''物流进度''发货没'时使用本工具。")
    public String queryOrder(@ToolParam(description = "5 位数字订单号") String orderNo) {
        return orderRepository.findByNo(orderNo)
                .map(o -> "订单 " + orderNo + " 当前状态：" + o.getStatus()
                        + "，物流：" + o.getLogistics())
                .orElse("未找到订单 " + orderNo);
    }

    // ================================================================
    // 作业一第 1 题：新增"查询退款进度"工具
    // ================================================================

    /**
     * 查询某笔订单的退款进度。
     *
     * description 的写法要点（决定模型能不能"选对"）：
     *   1. 开头必须点名"退款/售后"这个关键词，让模型一眼区分开 queryOrder（查订单状态）。
     *      ❌ 写成"根据订单号查询进度"——会和 queryOrder 打架，模型两个都可能选。
     *      ✅ 写成"查询退款进度 / 售后审核状态"——模型在用户说"退款"时几乎只会选它。
     *   2. 明确退款状态的候选值：待商家审核、待退货、退货中、待退款、退款成功、退款失败，
     *      帮助模型在 description 里写出这些词，触发概率更高。
     *   3. 必须强调"仅在订单已提交退款申请时使用"，避免模型在用户只问"订单到哪了"时误用。
     */
    @Tool(description = "查询某笔订单的退款/售后申请进度。"
            + "仅在订单已提交退款申请时使用。"
            + "当用户问'退款到账了吗''退款审核通过没''退货寄到哪了''售后处理到哪一步'时，"
            + "请调用本工具而不是 queryOrder。"
            + "退款状态候选值包括：待商家审核、待退货、退货中、待退款、退款成功、退款失败。")
    public String queryRefund(
            @ToolParam(description = "已提交退款申请的 5 位数字订单号") String orderNo) {

        Optional<RefundRecord> recordOpt = orderRepository.findRefundByOrderNo(orderNo);
        if (recordOpt.isEmpty()) {
            return "订单 " + orderNo + " 尚未提交退款申请，请先确认订单号是否正确，"
                    + "或引导用户在商品详情页发起退款。";
        }
        RefundRecord r = recordOpt.get();
        StringBuilder sb = new StringBuilder();
        sb.append("订单 ").append(orderNo).append(" 退款进度：\n");
        sb.append("  申请时间：").append(r.getApplyTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)).append('\n');
        sb.append("  当前状态：").append(r.getStatus()).append('\n');
        sb.append("  原因：").append(r.getReason()).append('\n');
        if (r.getLogisticsNo() != null) {
            sb.append("  退货物流：").append(r.getLogisticsCompany())
                    .append(' ').append(r.getLogisticsNo()).append('\n');
        }
        if ("退款成功".equals(r.getStatus())) {
            sb.append("  退款金额：￥").append(r.getAmount()).append("，已原路退回支付账户。");
        } else if ("退款失败".equals(r.getStatus())) {
            sb.append("  失败原因：").append(r.getFailReason());
        }
        return sb.toString();
    }

    /** 作业一第 1 题的核心说明：为什么 description 这么写 */
    public static final String DESCRIPTION_WRITING_RULES = """
            description 写法 4 条铁律（写不好模型就会乱选）：

            1) 【关键词锚定】开头 8~15 个字必须出现"区别性关键词"。
               queryOrder 锚定"订单状态/物流"，queryRefund 锚定"退款/售后"。
               用户问"退款到账没"时，模型只会在 description 里搜"退款"，
               两个方法的 description 开头若不出现各自关键词，命中概率会平分。

            2) 【使用场景】显式列出"当用户问 XXX 时调用本工具"，
               用自然语言覆盖用户可能的表达变体（同义词、简称、口语），
               相当于给模型写了一份"触发词字典"。

            3) 【排他约束】写"仅在 XXX 时使用"、"请调用本工具而不是 YYY"，
               对容易混淆的两个工具特别重要。不加这条，模型可能在应该查订单状态时
               误调 queryRefund，或者反过来。

            4) 【参数示例】用 @ToolParam 标注参数含义，
               模型会更准确地从用户话里抽取出正确的 orderNo。
               Spring AI / 原生 Function Calling 都支持这个注解。

            反面例子（老师改作业时扣分的那种）：
              ❌ "根据订单号查询信息"
                 —— 和 queryOrder 完全重名，模型只能靠运气选，
                 实际测试里会两个工具轮流被调用。
              ❌ 不写使用场景，只写业务含义
                 —— 模型需要自己推断什么时候用，准确度低。
            """;
}

// ---------------- 下面的接口 / 记录类型是最小桩实现 ----------------
// 真实项目里换成你的 Repository / Entity 即可。

interface OrderRepository {
    Optional<Order> findByNo(String orderNo);
    Optional<RefundRecord> findRefundByOrderNo(String orderNo);
}

class Order {
    private final String orderNo;
    private final String status;
    private final String logistics;

    public Order(String orderNo, String status, String logistics) {
        this.orderNo = orderNo;
        this.status = status;
        this.logistics = logistics;
    }

    public String getOrderNo() { return orderNo; }
    public String getStatus() { return status; }
    public String getLogistics() { return logistics; }
}

class RefundRecord {
    private final String orderNo;
    private final java.time.LocalDateTime applyTime;
    private final String status;            // 待商家审核 / 待退货 / 退货中 / 待退款 / 退款成功 / 退款失败
    private final String reason;
    private final String logisticsCompany;
    private final String logisticsNo;
    private final java.math.BigDecimal amount;
    private final String failReason;

    public RefundRecord(String orderNo, java.time.LocalDateTime applyTime, String status,
                        String reason, String logisticsCompany, String logisticsNo,
                        java.math.BigDecimal amount, String failReason) {
        this.orderNo = orderNo;
        this.applyTime = applyTime;
        this.status = status;
        this.reason = reason;
        this.logisticsCompany = logisticsCompany;
        this.logisticsNo = logisticsNo;
        this.amount = amount;
        this.failReason = failReason;
    }

    public String getOrderNo() { return orderNo; }
    public java.time.LocalDateTime getApplyTime() { return applyTime; }
    public String getStatus() { return status; }
    public String getReason() { return reason; }
    public String getLogisticsCompany() { return logisticsCompany; }
    public String getLogisticsNo() { return logisticsNo; }
    public java.math.BigDecimal getAmount() { return amount; }
    public String getFailReason() { return failReason; }
}

// Spring AI 的 @Tool / @ToolParam 注解在 org.springframework.ai.tool.annotation 包下，
// 这里用占位定义让文件可独立展示。真实项目请用 Spring AI / LangChain4j / LangGraph4j 的官方注解。
interface Tool {
    String description() default "";
}
interface ToolParam {
    String description() default "";
}
