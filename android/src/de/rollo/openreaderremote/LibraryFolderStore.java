package de.rollo.openreaderremote;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Iterator;
import java.util.Map;
import org.json.*;

/** One atomic private preference per paired PC, independent of SD/internal storage. */
final class LibraryFolderStore {
    private final SharedPreferences prefs;
    private final String key;
    LibraryFolderStore(Context c,String host){
        if(!StoredAudio.validScope(host))throw new IllegalArgumentException("Invalid library host");
        prefs=c.getSharedPreferences("library_folders",Context.MODE_PRIVATE);key="folders_"+host;
    }
    LibraryFolders read(){
        LibraryFolders model=new LibraryFolders();
        try{
            JSONObject data=new JSONObject(prefs.getString(key,"{}"));
            JSONArray folders=data.optJSONArray("folders");
            if(folders!=null)for(int i=0;i<Math.min(folders.length(),LibraryFolders.MAX_FOLDERS);i++){
                JSONObject f=folders.optJSONObject(i);if(f!=null)model.create(f.optString("id"),f.optString("name"));
            }
            JSONObject books=data.optJSONObject("books");
            if(books!=null){
                // Group first: avoid copying the map for every single restored book.
                java.util.LinkedHashMap<String,java.util.ArrayList<String>> grouped=new java.util.LinkedHashMap<>();
                Iterator<String> keys=books.keys();int n=0;
                while(keys.hasNext()&&n++<LibraryFolders.MAX_BOOKS){
                    String doc=keys.next(),folder=books.optString(doc,"");
                    if(LibraryFolders.validDoc(doc)&&LibraryFolders.validId(folder)&&model.exists(folder)){
                        grouped.computeIfAbsent(folder,f->new java.util.ArrayList<>()).add(doc);
                    }
                }
                for(Map.Entry<String,java.util.ArrayList<String>> e:grouped.entrySet())model.move(e.getValue(),e.getKey());
            }
            model.open(data.optString("last",""));
        }catch(Exception ignored){}
        return model;
    }
    boolean save(LibraryFolders model){
        try{
            JSONArray folders=new JSONArray();for(LibraryFolders.Folder f:model.list())folders.put(new JSONObject().put("id",f.id).put("name",f.name));
            JSONObject books=new JSONObject();for(Map.Entry<String,String> e:model.assignments().entrySet())books.put(e.getKey(),e.getValue());
            JSONObject data=new JSONObject().put("folders",folders).put("books",books).put("last",model.last());
            return prefs.edit().putString(key,data.toString()).commit();
        }catch(Exception e){return false;}
    }
}
