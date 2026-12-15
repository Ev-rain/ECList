package cn.eclist.yuzu;

public class PaymentParserTest {
    private static void expect(String name, String pkg, String title, String text,
                               double amount, String kind, String category) {
        PaymentParser.Parsed parsed = PaymentParser.parse(pkg, title, text, "", "");
        if (parsed == null) throw new AssertionError(name + " was not recognized");
        if (Math.abs(parsed.amount - amount) > 0.001 || !parsed.kind.equals(kind) || !parsed.category.equals(category)) {
            throw new AssertionError(name + " parsed as " + parsed.amount + ", " + parsed.kind + ", " + parsed.category);
        }
    }

    private static void ignored(String name, String pkg, String title, String text) {
        if (PaymentParser.parse(pkg, title, text, "", "") != null) throw new AssertionError(name + " was unexpectedly recognized");
    }

    public static void main(String[] args) {
        expect("WeChat expense", "com.tencent.mm", "微信支付", "你在 瑞幸咖啡 消费 ¥18.50", 18.50, "支出", "饮食");
        expect("Alipay income", "com.eg.android.alipaygphone", "支付宝", "收款到账：¥300.00，当前余额：¥1,000.00", 300, "收入", "其他");
        expect("bank expense", "com.icbc", "工商银行", "您尾号1234的银行卡支出 50.00 元，当前可用余额 950.00 元", 50, "支出", "其他");
        expect("refund is income", "com.eg.android.alipaygphone", "支付宝", "退款成功，退款金额：¥19.90", 19.90, "收入", "其他");
        expect("expense wording beats generic credit wording", "com.icbc", "工商银行", "银行卡消费支出 50.00 元，交易已入账", 50, "支出", "其他");
        expect("incoming transfer", "com.tencent.mm", "微信支付", "收到转账 ¥100.00", 100, "收入", "其他");
        expect("balance is not payment amount", "com.eg.android.alipaygphone", "支付宝", "付款成功，当前余额 ¥88.00", 0, "支出", "其他");
        expect("missing amount asks for review", "com.tencent.mm", "微信支付", "消费成功，金额待查询", 0, "支出", "其他");
        ignored("failed payment", "com.tencent.mm", "微信支付", "付款失败，¥18.50");
        ignored("coupon notification", "com.eg.android.alipaygphone", "支付宝", "优惠券到账，金额 ¥20");
        ignored("outgoing transfer", "com.tencent.mm", "微信支付", "向张三转账 ¥20.00");
        ignored("unrelated app", "com.example.shopping", "支付成功", "¥18.50");
        System.out.println("PaymentParser cases passed.");
    }
}
