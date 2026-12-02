package com.nguoiquanli.notiksb;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import java.lang.reflect.Field;

/** Resizes a live SystemUI battery drawable while retaining its own state and icon rendering. */
final class SamsungBatteryArtwork extends Drawable {
    private final Drawable source;
    private final Field widthField,heightField;
    private final int originalWidth,originalHeight;
    private final Rect originalBounds;
    private final Drawable.Callback originalCallback;
    private final Drawable.Callback forwardingCallback;
    private long lastRefresh;
    private int displayAlpha=255,displayColor=0xffffffff;
    void setAppearance(int alpha,int color){
        alpha=Math.max(0,Math.min(255,alpha));
        if(displayAlpha!=alpha || displayColor!=color){displayAlpha=alpha;displayColor=color;invalidateSelf();}
    }

    private SamsungBatteryArtwork(Drawable source,Field widthField,Field heightField)
            throws IllegalAccessException {
        this.source=source;
        this.widthField=widthField;
        this.heightField=heightField;
        originalWidth=widthField.getInt(source);
        originalHeight=heightField.getInt(source);
        originalBounds=new Rect(source.getBounds());
        originalCallback=source.getCallback();
        forwardingCallback=new Drawable.Callback(){
            @Override public void invalidateDrawable(Drawable who){
                if(originalCallback!=null)originalCallback.invalidateDrawable(who);
                SamsungBatteryArtwork.this.invalidateSelf();
            }
            @Override public void scheduleDrawable(Drawable who,Runnable what,long when){
                if(originalCallback!=null)originalCallback.scheduleDrawable(who,what,when);
                SamsungBatteryArtwork.this.scheduleSelf(what,when);
            }
            @Override public void unscheduleDrawable(Drawable who,Runnable what){
                if(originalCallback!=null)originalCallback.unscheduleDrawable(who,what);
                SamsungBatteryArtwork.this.unscheduleSelf(what);
            }
        };
        source.setCallback(forwardingCallback);
    }

    static SamsungBatteryArtwork from(Drawable drawable){
        if(drawable==null || !drawable.getClass().getName().contains("SamsungBatteryMeterDrawable"))return null;
        try {
            Field width=field(drawable.getClass(),"intrinsicWidth");
            Field height=field(drawable.getClass(),"intrinsicHeight");
            if(width.getType()!=int.class || height.getType()!=int.class)return null;
            return new SamsungBatteryArtwork(drawable,width,height);
        }catch(Throwable ignored){return null;}
    }

    private static Field field(Class<?> type,String name)throws NoSuchFieldException {
        for(Class<?> current=type;current!=null;current=current.getSuperclass())try {
            Field value=current.getDeclaredField(name);value.setAccessible(true);return value;
        }catch(NoSuchFieldException ignored){ }
        throw new NoSuchFieldException(name);
    }

    void refresh(){
        long now=SystemClock.uptimeMillis();
        if(now-lastRefresh>=1000){lastRefresh=now;invalidateSelf();}
    }

    @Override public void draw(Canvas canvas){
        Rect target=getBounds();
        if(target.isEmpty() || displayAlpha==0)return;
        synchronized(source){
            try {
                int width=target.width(),height=target.height();
                int savedWidth=widthField.getInt(source),savedHeight=heightField.getInt(source);
                Rect current=source.getBounds();
                if(current.left!=0 || current.top!=0 || current.right!=width || current.bottom!=height)
                    source.setBounds(0,0,width,height);
                widthField.setInt(source,width);heightField.setInt(source,height);
                Paint tint=new Paint(Paint.ANTI_ALIAS_FLAG);
                tint.setAlpha(displayAlpha);
                tint.setColorFilter(new PorterDuffColorFilter(displayColor,PorterDuff.Mode.SRC_IN));
                int checkpoint=canvas.saveLayer(target.left,target.top,target.right,target.bottom,tint);
                try {
                    canvas.translate(target.left,target.top);
                    canvas.clipRect(0,0,width,height);
                    source.draw(canvas);
                }finally{
                    canvas.restoreToCount(checkpoint);
                    widthField.setInt(source,savedWidth);
                    heightField.setInt(source,savedHeight);
                }
            }catch(Throwable ignored){ }
        }
    }

    void restore(){
        synchronized(source){
            try {
                if(source.getCallback()==forwardingCallback)source.setCallback(originalCallback);
                widthField.setInt(source,originalWidth);
                heightField.setInt(source,originalHeight);
                try {
                    java.lang.reflect.Method resize=source.getClass().getDeclaredMethod("resizeDrawable");
                    resize.setAccessible(true);resize.invoke(source);
                }catch(Throwable ignored){source.setBounds(originalBounds);}
            }catch(Throwable ignored){ }
        }
    }

    @Override public void setAlpha(int alpha){source.setAlpha(alpha);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter colorFilter){
        source.setColorFilter(colorFilter);invalidateSelf();
    }
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}

