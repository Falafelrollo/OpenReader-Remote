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
    private final Activity host;
    String base="",pairKey="";
    ConnectionStore(Activity host){this.host=host;load();}
    static boolean validBase(String value){try{URI u=new URI(value);return "https".equals(u.getScheme())&&u.getHost()!=null&&u.getHost().toLowerCase(java.util.Locale.ROOT).endsWith(".ts.net")&&u.getUserInfo()==null&&u.getQuery()==null&&u.getFragment()==null&&(u.getPath()==null||u.getPath().isEmpty()||u.getPath().equals("/"))&&(u.getPort()==-1||u.getPort()==443);}catch(Exception e){return false;}}
    private SecretKey secret() throws Exception {KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);java.security.Key k=ks.getKey("openreader.pair",null);if(k!=null)return (SecretKey)k;KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");gen.init(new KeyGenParameterSpec.Builder("openreader.pair",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());return gen.generateKey();}
    void load(){try{android.content.SharedPreferences prefs=host.getSharedPreferences("connection",Context.MODE_PRIVATE);String b=prefs.getString("base",""),s=prefs.getString("cipher",""),i=prefs.getString("iv","");if(!validBase(b)||s.isEmpty()||i.isEmpty())return;Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,secret(),new GCMParameterSpec(128,android.util.Base64.decode(i,android.util.Base64.NO_WRAP)));pairKey=new String(c.doFinal(android.util.Base64.decode(s,android.util.Base64.NO_WRAP)),StandardCharsets.UTF_8);base=b;}catch(Exception e){base="";pairKey="";}}
    void save(String b,String key) throws Exception {Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,secret());byte[] enc=c.doFinal(key.getBytes(StandardCharsets.UTF_8));host.getSharedPreferences("connection",Context.MODE_PRIVATE).edit().putString("base",b).putString("cipher",android.util.Base64.encodeToString(enc,android.util.Base64.NO_WRAP)).putString("iv",android.util.Base64.encodeToString(c.getIV(),android.util.Base64.NO_WRAP)).apply();base=b;pairKey=key;}
}
