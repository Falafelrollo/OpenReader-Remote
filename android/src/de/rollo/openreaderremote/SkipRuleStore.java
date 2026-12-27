package de.rollo.openreaderremote;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import java.util.ArrayList;

/** Rules are private phone preferences, shared across book parts and playback service. */
final class SkipRuleStore {
    static final String PREFS="phone_skip_rules",RULES="rules",ENABLED="enabled";
    static final class Rule {
        final String prefix;final boolean enabled;
        Rule(String prefix,boolean enabled){this.prefix=prefix;this.enabled=enabled;}
    }
    final SharedPreferences prefs;
    SkipRuleStore(Context c){prefs=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE);}
    boolean enabled(){return prefs.getBoolean(ENABLED,true);}
    void setEnabled(boolean enabled){prefs.edit().putBoolean(ENABLED,enabled).apply();}
    ArrayList<Rule> read(){
        ArrayList<Rule> result=new ArrayList<>();
        try{
            JSONArray a=new JSONArray(prefs.getString(RULES,"[]"));
            for(int i=0;i<a.length()&&result.size()<AutoSkipRules.MAX_RULES;i++){
                JSONObject row=a.optJSONObject(i);if(row==null)continue;
                String prefix=AutoSkipRules.prefix(row.optString("prefix"));
                if(!prefix.isEmpty())result.add(new Rule(prefix,row.optBoolean("enabled",true)));
            }
        }catch(JSONException ignored){}
        return result;
    }
    ArrayList<String> active(){
        ArrayList<String> result=new ArrayList<>();if(!enabled())return result;
        for(Rule rule:read())if(rule.enabled)result.add(rule.prefix);
        return result;
    }
    void save(ArrayList<Rule> rules)throws JSONException{
        JSONArray a=new JSONArray();
        for(Rule rule:rules)a.put(new JSONObject().put("prefix",rule.prefix).put("enabled",rule.enabled));
        prefs.edit().putString(RULES,a.toString()).apply();
    }
    void add(String input)throws JSONException{
        String prefix=AutoSkipRules.prefix(input);if(prefix.isEmpty())throw new IllegalArgumentException("Enter a short prefix starting with a letter or number, or #number.");
        ArrayList<Rule> rules=read();
        for(int i=0;i<rules.size();i++)if(AutoSkipRules.equivalent(rules.get(i).prefix,prefix)){
            rules.set(i,new Rule(rules.get(i).prefix,true));save(rules);setEnabled(true);return;
        }
        if(rules.size()>=AutoSkipRules.MAX_RULES)throw new IllegalStateException("Remove an old rule first.");
        rules.add(new Rule(prefix,true));save(rules);setEnabled(true);
    }
    void change(String prefix,Boolean enable)throws JSONException{
        ArrayList<Rule> rules=read();
        for(int i=0;i<rules.size();i++)if(AutoSkipRules.equivalent(rules.get(i).prefix,prefix)){
            if(enable==null)rules.remove(i);else rules.set(i,new Rule(rules.get(i).prefix,enable));
            save(rules);return;
        }
    }
}
