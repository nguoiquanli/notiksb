package com.nguoiquanli.notiksb;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.BatteryManager;
import android.os.SystemClock;

/** Battery silhouette drawn at the requested dimensions; text and charging mark use their own sizes. */
final class SamsungBatteryArtwork extends Drawable {
    private final Context context;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF shell=new RectF();
    private final Path outline=new Path();
    private int tint=Color.WHITE,level=100;
    private boolean charging;
    private long lastRead;

    SamsungBatteryArtwork(Context context){this.context=context.getApplicationContext();}

    void refresh(int color){
        boolean changed=tint!=color;
        tint=color;
        long now=SystemClock.uptimeMillis();
        if(lastRead==0 || now-lastRead>=1500){
            lastRead=now;
            try{
                Intent status=context.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if(status!=null){
                    int scale=status.getIntExtra(BatteryManager.EXTRA_SCALE,100);
                    int value=status.getIntExtra(BatteryManager.EXTRA_LEVEL,100);
                    int next=Math.max(0,Math.min(100,scale>0?Math.round(100f*value/scale):value));
                    int state=status.getIntExtra(BatteryManager.EXTRA_STATUS,0);
                    boolean plugged=state==BatteryManager.BATTERY_STATUS_CHARGING
                            || state==BatteryManager.BATTERY_STATUS_FULL;
                    changed|=level!=next || charging!=plugged;
                    level=next;charging=plugged;
                }
            }catch(Exception ignored){ }
        }
        if(changed)invalidateSelf();
    }

    @Override public void draw(Canvas canvas){
        Rect bounds=getBounds();
        if(bounds.isEmpty())return;
        float density=context.getResources().getDisplayMetrics().density;
        float w=bounds.width(),h=bounds.height();
        float iconSpace=charging?Math.min(h*0.55f,7*density):0;
        float gap=charging?Math.min(density,w*0.03f):0;
        shell.set(bounds.left,bounds.top,bounds.right-iconSpace-gap,bounds.bottom);
        float radius=Math.min(shell.height()/2f,shell.width()/2f);
        outline.reset();outline.addRoundRect(shell,radius,radius,Path.Direction.CW);
        paint.setStyle(Paint.Style.FILL);paint.setColor(tint);paint.setAlpha(68);
        canvas.drawPath(outline,paint);
        canvas.save();canvas.clipPath(outline);
        paint.setColor(tint);paint.setAlpha(255);
        canvas.drawRect(shell.left,shell.top,shell.left+shell.width()*level/100f,shell.bottom,paint);
        canvas.restore();

        paint.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(Math.min(10*density,h*0.68f));
        String text=Integer.toString(level);
        while(paint.measureText(text)>shell.width()-2*density && paint.getTextSize()>5*density)
            paint.setTextSize(paint.getTextSize()-density*0.5f);
        int opaque=(tint&0x00ffffff)|0xff000000;
        boolean light=Color.luminance(opaque)>0.5;
        paint.setColor(level>=55?(light?Color.BLACK:Color.WHITE):tint);
        paint.setAlpha(255);
        canvas.drawText(text,shell.centerX(),shell.centerY()-(paint.ascent()+paint.descent())/2f,paint);

        if(charging){
            float x=shell.right+gap+iconSpace*0.5f,y=shell.centerY();
            float size=Math.min(iconSpace,h*0.56f);
            Path bolt=new Path();
            bolt.moveTo(x+size*0.10f,y-size*0.52f);
            bolt.lineTo(x-size*0.36f,y+size*0.06f);
            bolt.lineTo(x-size*0.03f,y+size*0.06f);
            bolt.lineTo(x-size*0.13f,y+size*0.52f);
            bolt.lineTo(x+size*0.36f,y-size*0.09f);
            bolt.lineTo(x+size*0.03f,y-size*0.09f);
            bolt.close();paint.setColor(tint);canvas.drawPath(bolt,paint);
        }
    }

    @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
