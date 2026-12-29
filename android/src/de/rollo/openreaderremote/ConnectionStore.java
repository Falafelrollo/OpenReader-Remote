package de.rollo.openreaderremote;

import android.app.*;
import android.content.*;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class ConnectionStore {
    private final Context host;
    String base="",pairKey="";
    ConnectionStore(Context host){this.host=host;load();}
    static boolean validBase(String value){try{URI u=new URI(value);return "https".equals(u.getScheme())&&u.getHost()!=null&&u.getHost().toLowerCase(java.util.Locale.ROOT).endsWith(".ts.net")&&u.getUserInfo()==null&&u.getQuery()==null&&u.getFragment()==null&&(u.getPath()==null||u.getPath().isEmpty()||u.getPath().equals("/"))&&(u.getPort()==-1||u.getPort()==443);}catch(Exception e){return false;}}
    private SecretKey secret() throws Exception {KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);java.security.Key k=ks.getKey("openreader.pair",null);if(k!=null)return (SecretKey)k;KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder("openreader.pair",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());return gen.generateKey();}
    void load(){try{android.content.SharedPreferences prefs=host.getSharedPreferences("connection",Context.MODE_PRIVATE);String b=prefs.getString("base",""),s=prefs.getString("cipher",""),i=prefs.getString("iv","");if(!validBase(b)||s.isEmpty()||i.isEmpty())return;Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,android.util.Base64.decode(i,android.util.Base64.NO_WRAP)));pairKey=new String(c.doFinal(android.util.Base64.decode(s,android.util.Base64.NO_WRAP)),StandardCharsets.UTF_8);base=b;}catch(Exception e){base="";pairKey="";}}
    private static SharedPreferences settings(Context context){return context.getSharedPreferences("connection",Context.MODE_PRIVATE);}
    static String cacheHost(Context context,String base,String key){
        String raw=CacheIdentity.raw(base,key);return CacheIdentity.resolve(raw,settings(context).getString("cache_host_"+raw,""));
    }
    static String knownBridge(Context context,String base,String key){
        return settings(context).getString("bridge_identity_"+cacheHost(context,base,key),"");
    }
    static void rememberBridge(Context context,String base,String key,String identity){
        if(!StoredAudio.validScope(identity))return;
        synchronized(ConnectionStore.class){
            ConnectionStore current=new ConnectionStore(context);
            if(!base.equals(current.base)||!key.equals(current.pairKey))return; // ignore retired connection responses
            SharedPreferences p=settings(context);String slot="bridge_identity_"+cacheHost(context,base,key);
            String known=p.getString(slot,"");
            if(known.isEmpty())p.edit().putString(slot,identity).apply(); // never rebind an established namespace
        }
    }
    void save(String b,String key,boolean samePc,String incomingBridge) throws Exception {
        synchronized(ConnectionStore.class){
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,secret());byte[] enc=c.doFinal(key.getBytes(StandardCharsets.UTF_8));
            SharedPreferences prefs=settings(host);String raw=CacheIdentity.raw(b,key);
            String previous=base.isEmpty()||pairKey.isEmpty()?"":cacheHost(host,base,pairKey);
            String existing=prefs.getString("cache_host_"+raw,"");
            String chosen=CacheIdentity.chosen(raw,existing,previous,samePc,prefs.getString("bridge_identity_"+previous,""),incomingBridge,prefs.getString("bridge_identity_"+CacheIdentity.resolve(raw,existing),""));
            String identity=prefs.getString("bridge_identity_"+chosen,"");
            if(StoredAudio.validScope(identity)&&!CacheIdentity.sameBridge(identity,incomingBridge))throw new java.io.IOException("This saved connection could not be verified. Use the original PC or a new pairing key.");
            // Keep old files in their original namespace. Record verified identity
            // and credential mapping atomically with the new encrypted connection.
            SharedPreferences.Editor change=prefs.edit().putString("base",b).putString("cipher",android.util.Base64.encodeToString(enc,android.util.Base64.NO_WRAP)).putString("iv",android.util.Base64.encodeToString(c.getIV(),android.util.Base64.NO_WRAP)).putString("cache_host_"+raw,chosen);
            if(StoredAudio.validScope(incomingBridge))change.putString("bridge_identity_"+chosen,incomingBridge);
            if(!change.commit())throw new java.io.IOException("Could not save credentials");
            base=b;pairKey=key;
        }
    }
}
