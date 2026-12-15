package cn.eclist.yuzu;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.nio.charset.*;
import java.text.*;
import java.util.*;
import java.util.zip.*;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

/** Reads statement CSV exports selected by the user from the device. */
public final class BillImporter {
 public static final class Entry {
  public final long time;
  public final double amount;
  public final String kind,category,note,sourceId;
  Entry(long t,double a,String k,String c,String n,String id){time=t;amount=a;kind=k;category=c;note=n;sourceId=id;}
 }
 private BillImporter(){}
 public static ArrayList<Entry> read(Context context,Uri uri)throws Exception{
  ContentResolver resolver=context.getContentResolver();
  byte[] bytes;
  try(InputStream in=resolver.openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
   if(in==null)throw new IOException("无法读取选择的文件");
   byte[] buffer=new byte[8192];int count;
   while((count=in.read(buffer))!=-1){if(out.size()+count>12*1024*1024)throw new IOException("账单文件超过 12 MB");out.write(buffer,0,count);}
   bytes=out.toByteArray();
  }
  String content=bytes.length>=4&&bytes[0]=='P'&&bytes[1]=='K'?unpack(bytes):decode(bytes);
  if(content.startsWith("\uFEFF"))content=content.substring(1);
  char delimiter=delimiter(content);
  ArrayList<String[]> rows=parse(content,delimiter);
  int header=-1,date=-1,timePart=-1,amount=-1,flow=-1,expense=-1,income=-1,merchant=-1,status=-1,transactionId=-1;
  for(int r=0;r<Math.min(rows.size(),20);r++){
   String[] cells=rows.get(r);int d=find(cells,"交易创建时间","交易日期","发生日期","交易日","日期","创建时间","交易时间","发生时间","transaction date","date","time");
   int tp=find(cells,"交易时间","付款时间","发生时间","时间","transaction time","time");
   int a=find(cells,"金额(元)","交易金额","金额","amount","金额（元）","消费金额","实际金额");
   int f=find(cells,"收/支","收支类型","收支","交易收支","收支标识","direction","type");
   int e=find(cells,"支出金额","支出金额(元)","支出金额（元）","支出(元)","支出","debit","expense");
   int i=find(cells,"收入金额","收入金额(元)","收入金额（元）","收入(元)","收入","credit","income");
   if(d>=0&&(a>=0||e>=0||i>=0)){header=r;date=d;timePart=tp==d?-1:tp;amount=a;flow=f;expense=e;income=i;merchant=find(cells,"交易对方","商品","商品名称","商品说明","商品描述","商户名称","交易摘要","摘要","交易描述","对手信息","对方户名","备注","merchant","payee","description");status=find(cells,"交易状态","当前状态","状态","status");transactionId=find(cells,"交易号","交易单号","流水号","交易流水号","交易订单号","支付宝交易号","微信支付订单号","商户订单号","transaction id","transactionid","order id");break;}
  }
  if(header<0)throw new IOException("没有找到账单表头。请导出包含交易时间、收支金额等列的 CSV 文件。");
  ArrayList<Entry> entries=new ArrayList<>();
  for(int r=header+1;r<rows.size()&&entries.size()<10000;r++){
   String[] row=rows.get(r);String rawDate=cell(row,date);String statusValue=cell(row,status);if(statusValue.matches("(?s).*(交易关闭|已关闭|已撤销|交易失败|支付失败|订单关闭|closed|cancelled|failed).*"))continue;if(timePart>=0&&!cell(row,timePart).isEmpty()&&!rawDate.matches(".*\\d{1,2}:\\d{2}.*"))rawDate+=" "+cell(row,timePart);long time=parseTime(rawDate);if(time<=0)continue;
   double value=amount>=0?number(cell(row,amount)):0;
   double ex=expense>=0?number(cell(row,expense)):0;
   double inc=income>=0?number(cell(row,income)):0;
   String direction=flow>=0?cell(row,flow).trim():"";
   if(ex>0){value=ex;direction="支出";}else if(inc>0){value=inc;direction="收入";}
   if(!Double.isFinite(value)||value==0||Math.abs(value)>100000000)continue;
   String kind=direction(value,direction);value=Math.abs(value);
   String description=merchant>=0?cell(row,merchant).trim():"";
   String category=category(description+" "+(flow>=0?direction:""));
   String note=description.isEmpty()?"账单导入："+rawDate:"账单导入："+description;
   String id=transactionId>=0?cell(row,transactionId).trim():"";entries.add(new Entry(time,value,kind,category,note,id));
  }
  if(entries.isEmpty())throw new IOException("读取到了表头，但没有找到可导入的收支记录。请检查导出文件是否包含日期和金额。");
  return entries;
 }
 private static String unpack(byte[] bytes)throws Exception{
  LinkedHashMap<String,byte[]> files=new LinkedHashMap<>();
  try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(bytes))){ZipEntry entry;int total=0;while((entry=zip.getNextEntry())!=null){if(entry.isDirectory())continue;ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=zip.read(buffer))!=-1){total+=n;if(total>24*1024*1024)throw new IOException("账单压缩包解压后超过 24 MB");out.write(buffer,0,n);}files.put(entry.getName(),out.toByteArray());}}
  for(String key:files.keySet())if(key.toLowerCase(Locale.ROOT).endsWith(".xlsx"))return worksheet(files);
  for(String key:files.keySet())if(key.matches("xl/worksheets/sheet[0-9]+\\.xml"))return worksheet(files);
  for(Map.Entry<String,byte[]> file:files.entrySet())if(file.getKey().toLowerCase(Locale.ROOT).endsWith(".csv"))return decode(file.getValue());
  throw new IOException("压缩包中没有可读取的 CSV 或 Excel 账单。请选择支付 App 导出的账单文件。");
 }
 private static String decode(byte[] bytes)throws Exception{if(bytes.length>=2&&bytes[0]==(byte)0xff&&bytes[1]==(byte)0xfe)return StandardCharsets.UTF_16LE.decode(java.nio.ByteBuffer.wrap(bytes,2,bytes.length-2)).toString();if(bytes.length>=2&&bytes[0]==(byte)0xfe&&bytes[1]==(byte)0xff)return StandardCharsets.UTF_16BE.decode(java.nio.ByteBuffer.wrap(bytes,2,bytes.length-2)).toString();try{return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();}catch(CharacterCodingException e){return Charset.forName("GB18030").newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();}}
  private static XmlPullParser xml(byte[] b)throws Exception{XmlPullParserFactory factory=XmlPullParserFactory.newInstance();factory.setNamespaceAware(true);XmlPullParser parser=factory.newPullParser();parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL,false);parser.setInput(new ByteArrayInputStream(b),"UTF-8");return parser;}
 private static String worksheet(Map<String,byte[]> files)throws Exception{
   byte[] sheet=null,shared=files.get("xl/sharedStrings.xml");for(Map.Entry<String,byte[]> e:files.entrySet())if(e.getKey().matches("xl/worksheets/sheet[0-9]+\\.xml")){sheet=e.getValue();break;}if(sheet==null)throw new IOException("Excel 文件中没有找到工作表。");
   ArrayList<String> strings=new ArrayList<>();if(shared!=null){XmlPullParser p=xml(shared);StringBuilder value=null;while(p.getEventType()!=XmlPullParser.END_DOCUMENT){int event=p.getEventType();if(event==XmlPullParser.START_TAG&&"si".equals(p.getName()))value=new StringBuilder();else if(event==XmlPullParser.START_TAG&&"t".equals(p.getName())&&value!=null)value.append(p.nextText());else if(event==XmlPullParser.END_TAG&&"si".equals(p.getName())&&value!=null){strings.add(value.toString());value=null;}p.next();}}
   XmlPullParser p=xml(sheet);StringBuilder csv=new StringBuilder();TreeMap<Integer,String> values=null;while(p.getEventType()!=XmlPullParser.END_DOCUMENT){int event=p.getEventType();if(event==XmlPullParser.START_TAG&&"row".equals(p.getName()))values=new TreeMap<>();else if(event==XmlPullParser.START_TAG&&"c".equals(p.getName())&&values!=null){String ref=p.getAttributeValue(null,"r"),type=p.getAttributeValue(null,"t");int column=0;for(int k=0;ref!=null&&k<ref.length()&&Character.isLetter(ref.charAt(k));k++)column=column*26+Character.toUpperCase(ref.charAt(k))-'A'+1;column--;String value="";StringBuilder inline=new StringBuilder();while(true){int nested=p.next();if(nested==XmlPullParser.END_DOCUMENT)break;if(nested==XmlPullParser.END_TAG&&"c".equals(p.getName()))break;if(nested==XmlPullParser.START_TAG&&"v".equals(p.getName()))value=p.nextText();else if(nested==XmlPullParser.START_TAG&&"t".equals(p.getName())&&"inlineStr".equals(type))inline.append(p.nextText());}if("inlineStr".equals(type))value=inline.toString();else if("s".equals(type)&&!value.isEmpty()){int ix=Integer.parseInt(value);if(ix>=0&&ix<strings.size())value=strings.get(ix);}values.put(column,value);}else if(event==XmlPullParser.END_TAG&&"row".equals(p.getName())&&values!=null){int last=values.isEmpty()?-1:values.lastKey();for(int col=0;col<=last;col++){if(col>0)csv.append(',');csv.append('"').append(values.getOrDefault(col,"").replace(String.valueOf((char)34),String.valueOf((char)34)+String.valueOf((char)34))).append('"');}csv.append('\n');values=null;if(csv.length()>12*1024*1024)throw new IOException("Excel 账单超过 12 MB");}p.next();}return csv.toString();
 }
 private static int find(String[] row,String...aliases){
  for(int i=0;i<row.length;i++){String key=row[i].toLowerCase(Locale.ROOT).replaceAll("[\\s\\uFEFF:：]","");for(String alias:aliases)if(key.equals(alias.toLowerCase(Locale.ROOT).replaceAll("[\\s:：]","")))return i;}
  return -1;
 }
 private static String cell(String[] cells,int i){return i>=0&&i<cells.length?cells[i].trim():"";}
 private static double number(String value){String v=value.replace(",","").replace("，","").replace("¥","").replace("￥","").replace("元","").trim();if(v.isEmpty()||v.equals("-"))return 0;try{return Double.parseDouble(v);}catch(Exception e){return 0;}}
 private static long parseTime(String value){
  String s=value.trim().replace("年","-").replace("月","-").replace("日"," ");
  try{double serial=Double.parseDouble(s);if(serial>20000&&serial<100000){long whole=(long)Math.floor(serial);long seconds=Math.round((serial-whole)*86400);return java.time.LocalDate.of(1899,12,30).plusDays(whole).atStartOfDay(java.time.ZoneId.systemDefault()).plusSeconds(seconds).toInstant().toEpochMilli();}if(serial>10000000000d&&serial<10000000000000d)return (long)serial;}catch(Exception ignored){}
  String[] formats={"yyyy-MM-dd HH:mm:ss","yyyy-MM-dd HH:mm","yyyy/MM/dd HH:mm:ss","yyyy/MM/dd HH:mm","yyyy-MM-dd'T'HH:mm:ss","yyyy-MM-dd","yyyy/MM/dd","yyyyMMddHHmmss","yyyyMMdd"};
  for(String format:formats){SimpleDateFormat f=new SimpleDateFormat(format,Locale.CHINA);f.setLenient(false);try{return f.parse(s).getTime();}catch(Exception ignored){}}
  return -1;
 }
 private static char delimiter(String content){int[] score=new int[3];char[] choices={',','\t',';'};int lines=0;for(String line:content.split("\\R")){if(line.trim().isEmpty())continue;boolean quoted=false;for(int i=0;i<line.length();i++){char c=line.charAt(i);if(c=='"')quoted=!quoted;else if(!quoted){for(int j=0;j<choices.length;j++)if(c==choices[j])score[j]++;}}if(++lines>=30)break;}int best=0;for(int i=1;i<score.length;i++)if(score[i]>score[best])best=i;return choices[best];}
 private static String direction(double amount,String flow){
  String s=flow.toLowerCase(Locale.ROOT);
  if(s.contains("收入")||s.contains("入账")||s.contains("退款")||s.contains("收款")||s.contains("credit"))return "收入";
  if(s.contains("支出")||s.contains("消费")||s.contains("支付")||s.contains("扣款")||s.contains("debit")||s.contains("expense"))return "支出";
  return amount<0?"支出":"收入";
 }
 private static String category(String value){
  if(value.matches("(?s).*(医院|药店|医疗|诊所|挂号|药品|health).*"))return "医疗";
  if(value.matches("(?s).*(地铁|打车|滴滴|公交|加油|高铁|铁路|交通|出租).*"))return "交通";
  if(value.matches("(?s).*(餐|饭|食|奶茶|咖啡|外卖|美团|饿了么|面包).*"))return "饮食";
  if(value.matches("(?s).*(水电|房租|物业|租金).*"))return "住房";
  if(value.matches("(?s).*(超市|淘宝|京东|拼多多|购物|商店).*"))return "购物";
  return "其他";
 }
 private static ArrayList<String[]> parse(String content,char delimiter){
  ArrayList<String[]> rows=new ArrayList<>();ArrayList<String> row=new ArrayList<>();StringBuilder cell=new StringBuilder();boolean quoted=false;
  for(int i=0;i<content.length();i++){char ch=content.charAt(i);if(ch=='"'){if(quoted&&i+1<content.length()&&content.charAt(i+1)=='"'){cell.append('"');i++;}else quoted=!quoted;}else if(!quoted&&ch==delimiter){row.add(cell.toString());cell.setLength(0);}else if(!quoted&&(ch=='\r'||ch=='\n')){if(ch=='\r'&&i+1<content.length()&&content.charAt(i+1)=='\n')i++;row.add(cell.toString());cell.setLength(0);if(row.stream().anyMatch(x->!x.trim().isEmpty()))rows.add(row.toArray(new String[0]));row.clear();}else cell.append(ch);}
  row.add(cell.toString());if(row.stream().anyMatch(x->!x.trim().isEmpty()))rows.add(row.toArray(new String[0]));return rows;
 }
}
