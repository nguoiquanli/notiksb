package com.nguoiquanli.notiksb;

import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/** Common Java date tokens, Day.js aliases, and bracket literals. */
final class StatusDateFormat {
    private static final String[] TOKENS = {"yyyy","YYYY","MMMM","EEEE","dddd","SSS","MMM","EEE","ddd","YY","yy","MM","DD","HH","hh","mm","ss","ZZ","EE","dd","M","D","d","H","h","m","s","Z","A","a","E"};
    static String format(String pattern,Calendar date,Locale locale) {
        if(pattern==null)pattern="HH:mm";
        StringBuilder out=new StringBuilder();
        for(int i=0;i<pattern.length() && out.length()<256;) {
            char c=pattern.charAt(i);
            if(c=='[') {
                int end=pattern.indexOf(']',i+1);
                if(end>=0) { out.append(pattern,i+1,end);i=end+1;continue; }
            }
            boolean matched=false;
            for(String token:TOKENS) if(pattern.startsWith(token,i)) {
                out.append(value(token,date,locale));i+=token.length();matched=true;break;
            }
            if(!matched) {out.append(c);i++;}
        }
        return out.toString();
    }
    private static String value(String t,Calendar c,Locale locale) {
        int h=c.get(Calendar.HOUR_OF_DAY), day=c.get(Calendar.DAY_OF_WEEK)-1;
        DateFormatSymbols names=DateFormatSymbols.getInstance(locale);
        switch(t) {
            case "YYYY":return String.format(Locale.ROOT,"%04d",c.get(Calendar.YEAR));
            case "yyyy":return String.format(Locale.ROOT,"%04d",c.get(Calendar.YEAR));
            case "YY":return pad(c.get(Calendar.YEAR)%100);
            case "yy":return pad(c.get(Calendar.YEAR)%100);
            case "M":return ""+(c.get(Calendar.MONTH)+1);
            case "MM":return pad(c.get(Calendar.MONTH)+1);
            case "MMM":return names.getShortMonths()[c.get(Calendar.MONTH)];
            case "MMMM":return names.getMonths()[c.get(Calendar.MONTH)];
            case "D":return ""+c.get(Calendar.DAY_OF_MONTH);
            case "DD":return pad(c.get(Calendar.DAY_OF_MONTH));
            case "dd":return pad(c.get(Calendar.DAY_OF_MONTH));
            case "d":return ""+day;
            case "E":return shortDay(c,locale);
            case "EE":case "EEE":return shortDay(c,locale);
            case "EEEE":return names.getWeekdays()[c.get(Calendar.DAY_OF_WEEK)];
            case "ddd":return names.getShortWeekdays()[c.get(Calendar.DAY_OF_WEEK)];
            case "dddd":return names.getWeekdays()[c.get(Calendar.DAY_OF_WEEK)];
            case "H":return ""+h;
            case "HH":return pad(h);
            case "h":return ""+((h+11)%12+1);
            case "hh":return pad((h+11)%12+1);
            case "m":return ""+c.get(Calendar.MINUTE);
            case "mm":return pad(c.get(Calendar.MINUTE));
            case "s":return ""+c.get(Calendar.SECOND);
            case "ss":return pad(c.get(Calendar.SECOND));
            case "SSS":return String.format(Locale.ROOT,"%03d",c.get(Calendar.MILLISECOND));
            case "A":return new SimpleDateFormat("a",locale).format(c.getTime()).toUpperCase(locale);
            case "a":return new SimpleDateFormat("a",locale).format(c.getTime()).toLowerCase(locale);
            case "Z":case "ZZ": {
                int offset=c.getTimeZone().getOffset(c.getTimeInMillis())/60000;
                String sign=offset<0?"-":"+";offset=Math.abs(offset);
                return sign+pad(offset/60)+(t.equals("Z")?":":"")+pad(offset%60);
            }
        }
        return t;
    }
    private static String pad(int n) {return (n<10?"0":"")+n;}
    private static String shortDay(Calendar c,Locale locale) {
        if("vi".equals(locale.getLanguage())) {
            int day=c.get(Calendar.DAY_OF_WEEK);
            return day==Calendar.SUNDAY?"CN":"T"+day;
        }
        return DateFormatSymbols.getInstance(locale).getShortWeekdays()[c.get(Calendar.DAY_OF_WEEK)];
    }
}
