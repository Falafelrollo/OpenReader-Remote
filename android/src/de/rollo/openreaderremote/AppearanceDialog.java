package de.rollo.openreaderremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.*;
import android.view.View;
import android.graphics.Typeface;
import java.util.function.Consumer;

/** Preview changes locally and commit only when Apply is pressed. */
final class AppearanceDialog {
    private final Activity host;
    private final AppearanceSettings original;
    private final Consumer<AppearanceSettings> apply;
    private Spinner themes,shape,followMode,textColors;
    private SeekBar size,brightness,textStrength;
    private CheckBox systemBrightness,wordHighlight;
    private TextView brightnessLabel;
    private AlertDialog dialog;
    private TextView sizeLabel,previewHeading,previewText,strengthLabel;private ReaderSentenceView previewHighlight;
    private LinearLayout preview;
    AppearanceDialog(Activity host,AppearanceSettings original,Consumer<AppearanceSettings> apply){this.host=host;this.original=original;this.apply=apply;}
    private int dp(float v){return (int)(host.getResources().getDisplayMetrics().density*v+0.5f);}
    private TextView label(String value,int sp,boolean bold){TextView t=new TextView(host);t.setText(value);t.setTextSize(sp);t.setTextColor(original.palette.fg);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private void add(LinearLayout root,View view,int gap){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(gap);root.addView(view,lp);}
    private Spinner choices(String[] values){
        Spinner s=new Spinner(host);ArrayAdapter<String> a=new ArrayAdapter<>(host,android.R.layout.simple_spinner_item,values);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);s.setAdapter(a);return s;
    }
    private AppearanceSettings selected(){return new AppearanceSettings(AppearancePalette.ALL[Math.max(0,themes.getSelectedItemPosition())],shape.getSelectedItemPosition()==1,16+size.getProgress(),systemBrightness.isChecked()?BrightnessLevel.SYSTEM:BrightnessLevel.MIN+brightness.getProgress(),followMode.getSelectedItemPosition()==1,wordHighlight.isChecked(),textColors.getSelectedItemPosition(),textStrength.getProgress());}
    private void refresh(){
        AppearanceSettings next=selected();AppearancePalette p=next.palette;
        sizeLabel.setText("Reading text size: "+next.readingSize+" sp");
        strengthLabel.setText("Text intensity: "+next.textStrength+"%");
        brightnessLabel.setText(next.brightnessPercent==BrightnessLevel.SYSTEM?"Brightness: System default":"Brightness: "+next.brightnessPercent+"%");brightness.setEnabled(next.brightnessPercent!=BrightnessLevel.SYSTEM);
        if(dialog!=null&&dialog.isShowing()){next.brightness(host.getWindow());next.brightness(dialog.getWindow());}
        preview.setBackground(next.box(host,p.bg,14));previewHeading.setTextColor(p.accent);
        previewText.setTextSize(next.readingSize);previewText.setTextColor(next.readerColor(false,false));previewText.setBackground(next.box(host,p.panel,14));
        previewHighlight.setTextSize(next.readingSize);previewHighlight.setTextColor(next.readerColor(true,false));previewHighlight.setBackground(next.readerCard(host,true));
        String sample="This is the current sentence.";
        previewHighlight.setText(sample,next.wordHighlight?TextView.BufferType.SPANNABLE:TextView.BufferType.NORMAL);
        int start=sample.indexOf("current");previewHighlight.markWord(next.wordHighlight?start:-1,next.wordHighlight?start+"current".length():-1,next);
    }
    void show(){
        LinearLayout form=new LinearLayout(host);form.setOrientation(1);form.setPadding(dp(20),dp(8),dp(20),dp(12));
        ScrollView scroll=new ScrollView(host);scroll.addView(form);
        add(form,label("Color theme",14,true),4);String[] names=new String[AppearancePalette.ALL.length];for(int i=0;i<names.length;i++)names[i]=AppearancePalette.ALL[i].label;
        themes=choices(names);themes.setSelection(AppearancePalette.index(original.palette.key));themes.setContentDescription("Color theme");add(form,themes,12);
        add(form,label("Reading text color",14,true),4);textColors=choices(AppearancePalette.TEXT_COLORS);textColors.setSelection(original.textColor);textColors.setContentDescription("Reading text color");add(form,textColors,8);
        strengthLabel=label("",14,true);add(form,strengthLabel,3);textStrength=new SeekBar(host);textStrength.setMax(100);textStrength.setProgress(original.textStrength);textStrength.setContentDescription("Reading text intensity");add(form,textStrength,4);
        add(form,label("Dim or soften story text without changing buttons. Contrast stays readable.",12,false),12);
        add(form,label("Control and card corners",14,true),4);shape=choices(new String[]{"Rounded","Subtle"});shape.setSelection(original.compact?1:0);shape.setContentDescription("Control and card corners");add(form,shape,12);
        sizeLabel=label("",14,true);add(form,sizeLabel,3);size=new SeekBar(host);size.setMax(12);size.setProgress(original.readingSize-16);size.setContentDescription("Read along text size");add(form,size,10);
        preview=new LinearLayout(host);preview.setOrientation(1);preview.setPadding(dp(10),dp(10),dp(10),dp(10));
        previewHeading=label("READ ALONG PREVIEW",12,true);add(preview,previewHeading,6);
        previewText=label("The lantern illuminated the quiet path.",19,false);previewText.setPadding(dp(10),dp(8),dp(10),dp(8));add(preview,previewText,4);
        previewHighlight=new ReaderSentenceView(host);previewHighlight.setText("This is the current sentence.");previewHighlight.setTextSize(19);previewHighlight.setPadding(dp(10),dp(8),dp(10),dp(8));add(preview,previewHighlight,0);add(form,preview,12);
        add(form,label("Follow audio position",14,true),4);followMode=choices(new String[]{"Natural scrolling","Current sentence at top"});followMode.setSelection(original.followTop?1:0);followMode.setContentDescription("Follow audio position");add(form,followMode,12);
        wordHighlight=new CheckBox(host);wordHighlight.setText("Highlight spoken word");wordHighlight.setTextColor(original.palette.fg);wordHighlight.setChecked(original.wordHighlight);add(form,wordHighlight,3);add(form,label("Requires PC bridge v2.34. Falls back to sentence highlighting if timings are unavailable.",12,false),12);
        brightnessLabel=label("",14,true);add(form,brightnessLabel,3);
        systemBrightness=new CheckBox(host);systemBrightness.setText("Use system brightness");systemBrightness.setTextColor(original.palette.fg);systemBrightness.setChecked(original.brightnessPercent==BrightnessLevel.SYSTEM);add(form,systemBrightness,2);
        brightness=new SeekBar(host);brightness.setMax(BrightnessLevel.MAX-BrightnessLevel.MIN);brightness.setProgress((original.brightnessPercent==BrightnessLevel.SYSTEM?40:original.brightnessPercent)-BrightnessLevel.MIN);brightness.setContentDescription("App screen brightness");add(form,brightness,10);
        AdapterView.OnItemSelectedListener listen=new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> parent,View view,int position,long id){refresh();}public void onNothingSelected(AdapterView<?> parent){}};
        themes.setOnItemSelectedListener(listen);shape.setOnItemSelectedListener(listen);followMode.setOnItemSelectedListener(listen);textColors.setOnItemSelectedListener(listen);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int progress,boolean user){refresh();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});
        textStrength.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int progress,boolean user){refresh();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});
        brightness.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar s,int progress,boolean user){refresh();}public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}});
        systemBrightness.setOnCheckedChangeListener((v,checked)->refresh());wordHighlight.setOnCheckedChangeListener((v,checked)->refresh());
        refresh();
        AlertDialog d=new AlertDialog.Builder(host).setTitle("Appearance").setView(scroll).setPositiveButton("Apply",(v,w)->apply.accept(selected())).setNeutralButton("Default",null).setNegativeButton("Cancel",null).create();
        dialog=d;d.setOnDismissListener(v->{dialog=null;if(!host.isFinishing()&&!host.isDestroyed())AppearanceSettings.load(host).brightness(host.getWindow());});
        d.setOnShowListener(v->{d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(w->{themes.setSelection(0);textColors.setSelection(0);textStrength.setProgress(100);shape.setSelection(0);followMode.setSelection(0);wordHighlight.setChecked(false);size.setProgress(3);systemBrightness.setChecked(true);brightness.setProgress(40-BrightnessLevel.MIN);refresh();});refresh();});d.show();
    }
}
