package com.bruno.smash;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;

/** Exposição somente para leitura de UM APK na cache privada, via concessão
 * temporária do Android ao instalador. Nenhum caminho recebido é interpretado. */
public final class UpdateApkProvider extends ContentProvider {
    static final String MIME="application/vnd.android.package-archive";
    static final String AUTHORITY="com.bruno.smash.updates";
    static final Uri APK_URI=Uri.parse("content://"+AUTHORITY+"/apk");
    static File apk(Context c){return new File(new File(c.getCacheDir(),"updates"),"smash-update.apk");}
    private static boolean valid(Uri uri){return APK_URI.equals(uri);}
    @Override public boolean onCreate(){return true;}
    @Override public String getType(Uri uri){return valid(uri)?MIME:null;}
    @Override public ParcelFileDescriptor openFile(Uri uri,String mode) throws FileNotFoundException {
        if(!valid(uri)||!"r".equals(mode)||getContext()==null)throw new FileNotFoundException("APK não disponível");
        File f=apk(getContext());if(!f.isFile())throw new FileNotFoundException("APK não disponível");
        return ParcelFileDescriptor.open(f,ParcelFileDescriptor.MODE_READ_ONLY);
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort) {
        if(!valid(uri)||getContext()==null||!apk(getContext()).isFile())return null;
        String[] cols=projection!=null?projection:new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(cols,1);
        Object[] row=new Object[cols.length];
        for(int i=0;i<cols.length;i++){
            if(OpenableColumns.DISPLAY_NAME.equals(cols[i]))row[i]="smash-update.apk";
            else if(OpenableColumns.SIZE.equals(cols[i]))row[i]=apk(getContext()).length();
        }
        cursor.addRow(row);return cursor;
    }
    @Override public Uri insert(Uri uri,ContentValues v){throw new UnsupportedOperationException();}
    @Override public int update(Uri uri,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    @Override public int delete(Uri uri,String s,String[] a){throw new UnsupportedOperationException();}
}
