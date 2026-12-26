package app.hibiki;

import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import static app.hibiki.MainActivity.*;

/** Selection only. No permission grants, model loads, or task starts in this view. */
final class ConfirmationView extends LinearLayout {
    final TextView hint,file, duration, output, language, change;
    final LinearLayout languageRow;
    final ImageButton settings;
    final Button generate;
    final TextView parallel;

    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private <T extends View> T place(LinearLayout parent,T view,int w,int h,int top,float weight){
        LayoutParams lp=new LayoutParams(w>0?dp(w):w,h>0?dp(h):h,weight);
        lp.topMargin=dp(top);
        parent.addView(view,lp);
        return view;
    }
    private LinearLayout group(LinearLayout parent,int top,boolean column){
        LinearLayout g=place(parent,new LinearLayout(getContext()),MATCH,WRAP,top,0);
        g.setOrientation(column?VERTICAL:HORIZONTAL);
        if(!column)g.setGravity(Gravity.CENTER_VERTICAL);
        return g;
    }
    private TextView text(LinearLayout parent,String s,int size,int color,int top,boolean expand){
        TextView t=place(parent,new TextView(getContext()),expand?0:WRAP,WRAP,top,expand?1:0);
        t.setTextSize(size);t.setTextColor(color);t.setText(s);t.setIncludeFontPadding(false);
        return t;
    }
    private TextView value(LinearLayout parent,int color){
        TextView t=text(parent,"",16,color,0,true);
        t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        t.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        t.setPadding(dp(12),0,0,0);return t;
    }
    private void card(View v){
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(dp(20));bg.setColor(Color.WHITE);
        bg.setStroke(dp(1),0xffe3e9e5);v.setBackground(bg);
    }
    private void touch(View v, OnClickListener click){
        v.setBackgroundResource(android.R.drawable.list_selector_background);
        v.setFocusable(true);v.setOnClickListener(click);
    }
    private static final int MATCH=LayoutParams.MATCH_PARENT,WRAP=LayoutParams.WRAP_CONTENT;

    ConfirmationView(MainActivity a){
        super(a);
        setOrientation(VERTICAL);
        setPadding(dp(24),dp(30),dp(24),dp(48));
        LinearLayout header=group(this,0,false);
        place(header,new ImageView(a),36,36,0,0).setImageResource(R.drawable.mark);
        TextView title=text(header,a.getString(R.string.app_name),21,INK,0,true);
        title.setTypeface(Typeface.DEFAULT_BOLD);title.setPadding(dp(12),0,0,0);
        settings=place(header,new ImageButton(a),48,48,0,0);
        settings.setImageResource(R.drawable.adjust);
        settings.setContentDescription("离线模型");
        touch(settings,v->a.options());

        text(this,"已选视频",15,MUTED,56,false);
        LinearLayout media=group(this,14,false);
        card(media);media.setPadding(dp(16),dp(20),dp(8),dp(20));
        place(media,new ImageView(a),50,50,0,0).setImageResource(R.drawable.play);
        LinearLayout details=place(media,new LinearLayout(a),0,WRAP,0,1);
        details.setOrientation(VERTICAL);details.setPadding(dp(14),0,dp(4),0);
        file=text(details,"",17,INK,0,false);
        file.setTypeface(Typeface.DEFAULT_BOLD);
        file.setSingleLine(true);file.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        duration=text(details,"",14,MUTED,6,false);
        change=text(media,"更换",16,GREEN,0,false);
        change.setGravity(Gravity.CENTER);change.setMinWidth(dp(56));change.setMinHeight(dp(48));
        touch(change,v->a.pick(OPEN));

        TextView add=text(this,"＋ 继续添加视频",16,GREEN,4,false);
        add.setMinHeight(dp(48));add.setGravity(Gravity.CENTER_VERTICAL);
        touch(add,v->a.pick(ADD));
        text(this,"字幕设置",15,MUTED,16,false);
        LinearLayout box=group(this,14,true);card(box);
        languageRow=group(box,0,false);languageRow.setMinimumHeight(dp(70));
        languageRow.setPadding(dp(20),dp(12),dp(20),dp(12));
        text(languageRow,"任务语言",16,INK,0,false);
        language=value(languageRow,GREEN);
        TextView arrow=text(languageRow,"›",23,MUTED,0,false);
        arrow.setPadding(dp(14),0,0,0);
        touch(languageRow,v->a.chooseLanguage());
        place(box,new View(a),MATCH,1,0,0).setBackgroundColor(0xffe6ece8);
        LinearLayout row=group(box,0,false);row.setMinimumHeight(dp(70));
        row.setPadding(dp(20),dp(12),dp(20),dp(12));
        text(row,"输出文件",16,INK,0,false);output=value(row,0xff476658);
        OnClickListener reveal=v->new android.app.AlertDialog.Builder(a).setTitle("文件名")
            .setMessage(file.getText()+"\n\n"+output.getText()).setPositiveButton("关闭",null).show();
        details.setOnClickListener(reveal);row.setOnClickListener(reveal);

        parallel=text(this,"",16,GREEN,10,false);
        parallel.setMinHeight(dp(52));parallel.setGravity(Gravity.CENTER_VERTICAL);
        touch(parallel,v->a.chooseLanes());
        place(this,new Space(a),MATCH,0,20,1);
        hint=text(this,"简体中文 · 优先保存在视频旁",15,MUTED,16,false);
        ((LayoutParams)hint.getLayoutParams()).gravity=Gravity.CENTER_HORIZONTAL;
        generate=place(this,a.action(true),MATCH,WRAP,20,0);
        generate.setText("生成字幕");
        generate.setOnClickListener(v->a.confirm());
    }
    void batch(int count,int lanes){
        parallel.setVisibility(VISIBLE);
        generate.setText(count>1?"批量生成字幕":"生成字幕");
        if(count<2){parallel.setText("检查文件夹中的同名字幕  ›");return;}
        duration.setText("共 "+count+" 个 · 以上为首个");
        output.setText("各视频所在文件夹");
        parallel.setText("并行数量    "+(lanes==0?"智能":lanes==1?"逐个处理":"同时 "+lanes+" 个")+"   ›");
    }
    static String time(long ms){
        if(ms<=0)return "时长未知";
        long seconds=Math.max(1,ms/1000);
        long h=seconds/3600,m=seconds/60%60,s=seconds%60;
        return (h>0?h+" 小时 ":"")+(m>0||h>0?m+" 分 ":"")+s+" 秒";
    }
    void render(String name,long ms,boolean english){
        file.setText(name==null?"正在读取文件名":name.isEmpty()?"未命名视频":name);
        output.setText(name==null?"…":FilesIO.subtitleName(name));
        duration.setText(ms==0?"正在读取时长":time(ms));
        generate.setEnabled(name!=null);
        generate.setAlpha(name==null?.5f:1f);
        language.setText(english?"英语":"日语");
        languageRow.setContentDescription("音轨语言，"+language.getText()+"，点按切换");
    }
}
