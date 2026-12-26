package de.rollo.openreaderremote;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

// Only explicitly shared, versioned APKs from the private cache are readable.
public final class UpdateFileProvider extends ContentProvider {
    static final String AUTHORITY="de.rollo.openreaderremote.updates";
    static final String MIME="application/vnd.android.package-archive";
    static File file(android.content.Context c,String hash){return new File(new File(c.getCacheDir(),"or-updates"),hash+".apk");}
    static Uri uri(String hash){return Uri.parse("content://"+AUTHORITY+"/"+hash+".apk");}
    private File resolve(Uri u){
        String p=u.getPath();
        if(!AUTHORITY.equals(u.getAuthority())||p==null||!p.matches("/[a-f0-9]{64}\\.apk"))throw new SecurityException("Invalid update path");
        return file(getContext(),p.substring(1,65));
    }
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri u){resolve(u);return MIME;}
    @Override public ParcelFileDescriptor openFile(Uri u,String mode)throws FileNotFoundException{
        if(!"r".equals(mode))throw new SecurityException("Read only");
        return ParcelFileDescriptor.open(resolve(u),ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri u,String[] projection,String selection,String[] args,String sort){
        File f=resolve(u);
        String[] cols=projection==null?new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE}:projection;
        MatrixCursor c=new MatrixCursor(cols);Object[] row=new Object[cols.length];
        for(int i=0;i<cols.length;i++){if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))row[i]="OpenReader Remote.apk";else if(OpenableColumns.SIZE.equals(cols[i]))row[i]=f.length();}
        c.addRow(row);return c;
    }
    @Override public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
}
