package cn.eclist.yuzu;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.app.*;
import android.content.Intent;
import android.os.*;
import java.util.regex.*;
import java.util.*;
public class PaymentListener extends NotificationListenerService {
 static boolean has(String s,String...keys){for(String k:keys)if(s.contains(k))return true;return false;}
 void tell(String kind,double amount,String category,long when){
  Intent intent=new Intent(this,MainActivity.class);
  intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP);
  PendingIntent pi=PendingIntent.getActivity(this,(int)(when&0x7fffffff),intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  NotificationManager manager=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
  if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(new NotificationChannel("payment_import","自动识别待确认",NotificationManager.IMPORTANCE_DEFAULT));
  Notification.Builder b=new Notification.Builder(this);
  if(Build.VERSION.SDK_INT>=26)b.setChannelId("payment_import");
  manager.notify((int)(when&0x7fffffff),b.setSmallIcon(android.R.drawable.ic_menu_info_details).setContentTitle("识别到一笔"+kind).setContentText(String.format(Locale.CHINA,"%s · ¥%.2f · 点按确认账户",category,amount)).setContentIntent(pi).setAutoCancel(true).build());
 }
 @Override public void onNotificationPosted(StatusBarNotification status){
  try{
   String pkg=status.getPackageName(),lower=pkg.toLowerCase(Locale.ROOT);
   boolean wx=lower.contains("tencent.mm"),ali=lower.contains("alipay");
   boolean bank=lower.contains("unionpay")||lower.contains("bank")||lower.contains("cmbchina")||lower.contains("icbc")||lower.contains("ccb")||lower.contains("abchina")||lower.contains("pingan")||lower.contains("citic")||lower.contains("bankcomm")||lower.contains("spdb");
   if(!wx&&!ali&&!bank)return;
   Notification notification=status.getNotification();if(notification==null||notification.extras==null)return;
   Bundle extras=notification.extras;
   String title=String.valueOf(extras.getCharSequence(Notification.EXTRA_TITLE,""));
   String body=String.valueOf(extras.getCharSequence(Notification.EXTRA_TEXT,""));
   String source=(title+" "+body).replace(",","").replace("，","");
   if(source.length()>700||has(source,"红包","转账给","收款到账","退款","已到账"))return;
   if(!has(source,"支付","付款","消费","扣款","支出","收入","收款","到账"))return;
   Matcher matcher=Pattern.compile("(?:[¥￥]\\s*|人民币\\s*|CNY\\s*|RMB\\s*|(?:支付|付款|消费|扣款|支出)\\s*(?:金额)?\\s*[¥￥]?\\s*)([0-9]{1,8}(?:\\.[0-9]{1,2})?)|([0-9]{1,8}(?:\\.[0-9]{1,2})?)\\s*元").matcher(source);
   if(!matcher.find())return;
   double amount=Double.parseDouble(matcher.group(1)!=null?matcher.group(1):matcher.group(2));
   if(amount<=0||amount>10000000)return;
   long when=status.getPostTime(), interval=when/30000;
   String account=ali?"支付宝":wx?"微信钱包":"招商银行";
   android.content.SharedPreferences seen=getSharedPreferences("payment_notification_dedup",0);
   long token=(interval<<17)^((long)(amount*100))^((long)source.hashCode()<<16);
   if(seen.getLong(account,0)==token)return;
   seen.edit().putLong(account,token).apply();
   String kind=has(source,"收入","收款","到账")?"收入":"支出";
   String category=has(source,"医院","药","诊所","挂号","医疗","药店")?"医疗":
      has(source,"地铁","打车","滴滴","公交","加油","高铁","铁路")?"交通":
      has(source,"奶茶","咖啡","餐","饭","外卖","食","面包")?"饮食":
      has(source,"水电","房租","物业")?"住房":
      has(source,"淘宝","京东","拼多多","商店","超市")?"购物":"其他";
   Store store=new Store(this);
   if(!store.accounts().containsKey(account)){LinkedHashMap<String,Double> accounts=store.accounts();if(accounts.isEmpty())return;account=accounts.keySet().iterator().next();}
   store.add(amount,kind,category,account,source.substring(0,Math.min(100,source.length())),when,true);
   tell(kind,amount,category,when);
  }catch(Exception ignored){}
 }
}
