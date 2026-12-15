package cn.eclist.yuzu;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.ComponentName;
import android.os.Build;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public class PaymentListener extends NotificationListenerService {
    @Override public void onListenerDisconnected() {
        super.onListenerDisconnected();
        requestRebind(new ComponentName(getPackageName(), PaymentListener.class.getName()));
    }

    @Override public void onNotificationPosted(StatusBarNotification status) {
        try {
            Notification notification = status.getNotification();
            if (notification == null || notification.extras == null) return;
            CharSequence titleValue = notification.extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence textValue = notification.extras.getCharSequence(Notification.EXTRA_TEXT);
            CharSequence bigValue = notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            CharSequence summaryValue = notification.extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT);
            CharSequence subTextValue = notification.extras.getCharSequence(Notification.EXTRA_SUB_TEXT);
            CharSequence[] lines = notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            CharSequence tickerValue = notification.tickerText;
            String title = titleValue == null ? "" : titleValue.toString();
            String text = textValue == null ? "" : textValue.toString();
            StringBuilder expanded = new StringBuilder(bigValue == null ? "" : bigValue.toString());
            if (summaryValue != null) expanded.append(' ').append(summaryValue);
            if (subTextValue != null) expanded.append(' ').append(subTextValue);
            if (lines != null) for (CharSequence line : lines) if (line != null) expanded.append(' ').append(line);
            String bigText = expanded.toString();
            String ticker = tickerValue == null ? "" : tickerValue.toString();

            PaymentParser.Parsed parsed = PaymentParser.parse(status.getPackageName(), title, text, bigText, ticker);
            if (parsed == null) return;

            Store store = new Store(this);
            String account = resolveAccount(store.accounts(), parsed.accountHint);
            if (account == null) return;
            String signature = String.join("|", status.getPackageName(), String.valueOf(status.getUserId()),
                status.getKey(), String.valueOf(status.getPostTime()), title, text, bigText);
            String sourceId = UUID.nameUUIDFromBytes(signature.getBytes(StandardCharsets.UTF_8)).toString();
            long id = store.addRecognized(parsed.amount, parsed.kind, parsed.category, account, parsed.note,
                status.getPostTime(), sourceId);
            if (id > 0) notifyForConfirmation(id, parsed);
        } catch (RuntimeException ignored) {
            // Malformed or unsupported notification content is ignored on-device.
        }
    }

    private String resolveAccount(Map<String,Double> accounts, String hint) {
        if (accounts.isEmpty()) return "请选择账户";
        if (accounts.containsKey(hint)) return hint;
        ArrayList<String> bankMatches = new ArrayList<>();
        for (String name : accounts.keySet()) {
            if (hint.equals("微信钱包") && (name.contains("微信") || name.contains("零钱"))) return name;
            if (hint.equals("支付宝") && (name.contains("支付宝") || name.contains("余额宝"))) return name;
            if (isBankAccount(name)) {
                if (hint.equals("银行卡")) bankMatches.add(name);
                else if (sameBank(name, hint)) return name;
            }
        }
        if (hint.equals("银行卡") && bankMatches.size() == 1) return bankMatches.get(0);
        return "请选择账户";
    }

    private boolean isBankAccount(String name) {
        return name.contains("银行") || name.contains("银行卡") || name.contains("信用卡") ||
            name.contains("工行") || name.contains("建行") || name.contains("农行") || name.contains("中行") ||
            name.contains("招行") || name.contains("交行") || name.contains("平安");
    }

    private boolean sameBank(String account, String bank) {
        String[][] aliases = {
            {"招商银行", "招商", "招行"}, {"工商银行", "工商", "工行"},
            {"建设银行", "建设", "建行"}, {"农业银行", "农业", "农行"},
            {"中国银行", "中行"}, {"平安银行", "平安"},
            {"交通银行", "交通", "交行"}, {"中信银行", "中信"},
            {"浦发银行", "浦发"}, {"邮储银行", "邮政储蓄", "邮储"},
            {"兴业银行", "兴业"}, {"民生银行", "民生"}, {"光大银行", "光大"},
            {"广发银行", "广发"}, {"华夏银行", "华夏"}
        };
        for (String[] group : aliases) {
            boolean bankMatches = false, accountMatches = false;
            for (String alias : group) {
                if (bank.contains(alias)) bankMatches = true;
                if (account.contains(alias)) accountMatches = true;
            }
            if (bankMatches && accountMatches) return true;
        }
        return account.contains(bank) || bank.contains(account) && account.length() >= 3;
    }

    private void notifyForConfirmation(long id, PaymentParser.Parsed parsed) {
        NotificationManager manager = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        if (manager == null) return;
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(new NotificationChannel(
                "payment_import", "自动识别待确认", NotificationManager.IMPORTANCE_DEFAULT));
        }
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(MainActivity.EXTRA_RECOGNIZED_TRANSACTION_ID, id);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent action = PendingIntent.getActivity(this, (int)(id & 0x7fffffff), intent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("识别到一笔" + parsed.kind)
            .setContentText(parsed.amount > 0
                ? parsed.category + " · ¥" + String.format(Locale.CHINA, "%.2f", parsed.amount) + " · 点按核对"
                : parsed.category + " · 金额待补 · 点按填写")
            .setContentIntent(action)
            .setAutoCancel(true);
        if (Build.VERSION.SDK_INT >= 26) builder.setChannelId("payment_import");
        manager.notify((int)(id & 0x7fffffff), builder.build());
    }
}
