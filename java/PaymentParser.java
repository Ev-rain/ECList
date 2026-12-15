package cn.eclist.yuzu;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses payment notifications locally before they enter the confirmation queue. */
final class PaymentParser {
    static final class Parsed {
        final double amount;
        final String kind;
        final String category;
        final String accountHint;
        final String note;
        final String channel;

        Parsed(double amount, String kind, String category, String accountHint, String note, String channel) {
            this.amount = amount;
            this.kind = kind;
            this.category = category;
            this.accountHint = accountHint;
            this.note = note;
            this.channel = channel;
        }
    }

    private static final Pattern CURRENCY_AMOUNT = Pattern.compile(
        "(?:[¥￥]\\s*|(?:人民币|CNY|RMB)\\s*)([0-9][0-9,]*(?:\\.[0-9]{1,2})?)",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PAYMENT_AMOUNT = Pattern.compile(
        "(?:有一笔|一笔)(?:支出|消费)?([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*元|" +
        "(?:已支付|已付款|支付成功|付款成功|付款|支付|支出|消费|扣款|收入|收款|退款)(?:金额)?[:：]?" +
        "(?:人民币|CNY|RMB|[¥￥])?([0-9][0-9,]*(?:\\.[0-9]{1,2})?)(?:元)?",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern KEYWORD_AMOUNT = Pattern.compile(
        "(?:金额|支出|消费|付款|支付|扣款|收入|收款|到账)\\s*[:：]?\\s*(?:(?:人民币|CNY|RMB)\\s*)?" +
        "([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*元?",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern YUAN_AMOUNT = Pattern.compile(
        "([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*元"
    );
    private static final String[] BALANCE_WORDS = {"余额", "可用", "剩余", "账户余", "卡内", "余款", "可取"};
    private static final Pattern MERCHANT = Pattern.compile(
        "(?:你在|商户(?:名称)?[:：]|收款方[:：]|付款给|向)([^,，。;；]+?)" +
        "(?:消费|付款|支付|扣款|收款|成功|[¥￥]|[0-9]|$)"
    );

    private PaymentParser() {}

    static Parsed parse(String packageName, String title, String text, String bigText, String ticker) {
        String pkg = packageName == null ? "" : packageName.toLowerCase(Locale.ROOT);
        String source;
        String account;
        boolean wechat = pkg.equals("com.tencent.mm");
        boolean alipay = pkg.equals("com.eg.android.alipaygphone") || pkg.contains("alipay");
        boolean bank = isBankPackage(pkg);
        if (wechat) {
            source = "微信";
            account = "微信钱包";
            if (!isWeChatPaymentTitle(title)) return null;
        } else if (alipay) {
            source = "支付宝";
            account = "支付宝";
        } else if (bank) {
            source = "银行卡";
            account = bankName(pkg);
        } else {
            return null;
        }

        String raw = normalize(join(title, text, bigText, ticker));
        if (raw.isEmpty() || raw.length() > 700) return null;
        String content = raw.split("[，,]\\s*(?:点击|查看|领取|获得)", 2)[0];
        if (contains(content, "支付失败", "付款失败", "交易失败", "退款失败", "转账失败", "红包封面", "优惠券", "邀请好友", "还款提醒")) return null;
        boolean incomingTransfer = contains(content, "收款到账", "收到转账", "转账已到账", "转账到账", "给你转了", "向你转账", "转入");
        boolean amountlessPayment = (wechat && contains(content, "微信支付凭证", "支付凭证", "收款到账", "成功收款", "收款成功", "收到转账")) ||
            (alipay && contains(content, "给你转了", "收到转账", "转账到账", "向你转账"));
        if (content.contains("转账") && !incomingTransfer) return null;

        boolean refund = contains(content, "退款", "已退回", "原路退回", "退还金额");
        boolean strongIncome = contains(content, "收款到账", "成功收款", "已收款", "收款成功", "收到一笔", "收到转账", "收到红包", "收到款项", "收入", "红包到账", "给你转了", "向你转账", "转账已到账", "转账到账", "转入");
        boolean expense = contains(content, "已支付", "已付款", "支付成功", "付款成功", "支出", "出账", "消费", "扣款", "刷卡", "付款", "支付");
        boolean genericIncome = contains(content, "入账", "到账", "收款") && !content.contains("收款方");
        boolean income = refund || strongIncome || !expense && genericIncome;
        if (!income && !expense) return null;
        String kind = income ? "收入" : "支出";

        Double amount = amount(content);
        if (amount != null && (!Double.isFinite(amount) || amount <= 0 || amount > 10000000)) return null;

        String category = category(content);
        Matcher merchantMatcher = MERCHANT.matcher(content);
        String merchant = merchantMatcher.find() ? sanitize(merchantMatcher.group(1)) : "";
        if (merchant.isEmpty()) merchant = amountlessPayment ? "金额待补" : source + "通知";
        return new Parsed(amount == null ? 0 : amount, kind, category, account, merchant, source);
    }

    private static Double amount(String text) {
        String raw = first(PAYMENT_AMOUNT, text);
        if (raw == null) raw = first(KEYWORD_AMOUNT, text);
        if (raw == null) raw = firstUnambiguousAmount(CURRENCY_AMOUNT, text);
        if (raw == null) raw = firstUnambiguousAmount(YUAN_AMOUNT, text);
        if (raw == null) return null;
        try {
            return Double.parseDouble(raw.replace(",", ""));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String firstUnambiguousAmount(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        while (matcher.find()) {
            int beforeStart = Math.max(0, matcher.start() - 14);
            String context = text.substring(beforeStart, matcher.start());
            if (contains(context, BALANCE_WORDS)) continue;
            return matcher.group(1);
        }
        return null;
    }

    private static String first(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) return null;
        for (int i = 1; i <= matcher.groupCount(); i++) if (matcher.group(i) != null) return matcher.group(i);
        return null;
    }

    private static String category(String text) {
        if (contains(text, "医院", "药店", "药房", "挂号", "诊所", "医疗", "药品")) return "医疗";
        if (contains(text, "地铁", "公交", "打车", "滴滴", "出租车", "加油", "停车", "高铁", "铁路")) return "交通";
        if (contains(text, "外卖", "餐饮", "餐厅", "饭店", "奶茶", "咖啡", "早餐", "午餐", "晚餐", "超市食品")) return "饮食";
        if (contains(text, "房租", "物业", "水电", "燃气费", "供暖")) return "住房";
        if (contains(text, "淘宝", "天猫", "京东", "拼多多", "商场", "便利店", "超市")) return "购物";
        if (contains(text, "学费", "培训", "课程", "学校", "书店")) return "教育";
        if (contains(text, "电影", "游戏", "音乐", "会员", "演出", "娱乐")) return "娱乐";
        return "其他";
    }

    private static boolean isWeChatPaymentTitle(String title) {
        String value = title == null ? "" : title.trim();
        return value.equals("微信支付") || value.equals("微信收款助手") || value.equals("微信支付凭证");
    }

    private static boolean isBankPackage(String pkg) {
        return pkg.contains("chinamworld") || pkg.contains("bankofchina") || pkg.startsWith("com.boc") ||
            pkg.contains("unionpay") || pkg.contains("cmbchina") || pkg.contains("icbc") ||
            pkg.contains("ccb") || pkg.contains("abchina") || pkg.contains("pingan") ||
            pkg.contains("citic") || pkg.contains("bankcomm") || pkg.contains("spdb") ||
            pkg.contains("bank");
    }

    private static String bankName(String pkg) {
        if (pkg.contains("chinamworld") || pkg.contains("bankofchina") || pkg.startsWith("com.boc")) return "中国银行";
        if (pkg.contains("cmbchina")) return "招商银行";
        if (pkg.contains("icbc")) return "工商银行";
        if (pkg.contains("ccb")) return "建设银行";
        if (pkg.contains("abchina")) return "农业银行";
        if (pkg.contains("pingan")) return "平安银行";
        if (pkg.contains("citic")) return "中信银行";
        if (pkg.contains("bankcomm")) return "交通银行";
        if (pkg.contains("spdb")) return "浦发银行";
        return "银行卡";
    }

    private static boolean contains(String text, String... words) {
        for (String word : words) if (text.contains(word)) return true;
        return false;
    }

    private static String join(String... values) {
        StringBuilder result = new StringBuilder();
        for (String value : values) {
            if (value == null || value.trim().isEmpty()) continue;
            if (result.length() > 0) result.append(' ');
            result.append(value.trim());
        }
        return result.toString();
    }

    private static String normalize(String value) {
        return value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').replaceAll("\\s+", "").trim();
    }

    private static String sanitize(String value) {
        return value.trim().replaceAll("[：:，,。;；¥￥].*$", "").trim();
    }
}
