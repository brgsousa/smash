package com.bruno.smash;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

/** Consulta e transporte do APK público do Smash. Sem credenciais ou dependências de Android. */
final class UpdateRelease {
    static final String API = "https://api.github.com/repos/brgsousa/smash/releases/latest";
    static final String DOWNLOAD = "https://github.com/brgsousa/smash/releases/download/";
    static final long MAX_APK = 64L * 1024 * 1024;
    static final int MAX_JSON = 512 * 1024;
    final String version, tag, url, hash, notes;
    final long size;

    private UpdateRelease(String version, String tag, String url, String hash, long size, String notes) {
        this.version=version; this.tag=tag; this.url=url; this.hash=hash; this.size=size; this.notes=notes;
    }

    private static int[] parts(String s) {
        if (s==null || !s.matches("(0|[1-9][0-9]{0,8})(\\.(0|[1-9][0-9]{0,8})){1,3}"))
            throw new IllegalArgumentException("Versão inválida");
        String[] values=s.split("\\.");
        int[] a=new int[4];
        for(int i=0;i<values.length;i++)a[i]=Integer.parseInt(values[i]);
        return a;
    }
    static int compareVersions(String a, String b) {
        int[] x=parts(a), y=parts(b);
        for(int i=0;i<x.length;i++)if(x[i]!=y[i])return Integer.compare(x[i],y[i]);
        return 0;
    }

    static UpdateRelease parseLatest(String json,String current) throws Exception {
        JSONObject r=new JSONObject(json);
        if(r.optBoolean("draft",true)||r.optBoolean("prerelease",true))return null;
        String tag=r.optString("tag_name","");
        if(!tag.startsWith("v"))throw new IOException("Tag de release inválida");
        String version=tag.substring(1);
        if(compareVersions(version,current)<=0)return null;
        String apk="smash-"+tag+".apk", url=DOWNLOAD+tag+"/"+apk;
        JSONArray assets=r.optJSONArray("assets");
        if(assets!=null)for(int i=0;i<assets.length();i++) {
            JSONObject a=assets.optJSONObject(i);
            if(a==null||!apk.equals(a.optString("name")))continue;
            long size=a.optLong("size",-1);
            String digest=a.optString("digest","").toLowerCase(Locale.ROOT);
            if(!"uploaded".equals(a.optString("state")) || !url.equals(a.optString("browser_download_url"))
                    || size<=0||size>MAX_APK||!digest.matches("sha256:[a-f0-9]{64}"))
                throw new IOException("APK do release sem metadados de integridade válidos");
            String notes=r.optString("body","").trim();
            if(notes.length()>550)notes=notes.substring(0,547)+"…";
            return new UpdateRelease(version,tag,url,digest.substring(7),size,notes);
        }
        throw new IOException("Release ainda sem o APK oficial");
    }

    private static HttpsURLConnection open(String address,boolean api) throws IOException {
        URL u=new URL(address);
        for(int i=0;i<6;i++) {
            if(!allowedUrl(u,api))throw new IOException("Endereço fora do GitHub");
            HttpsURLConnection c=(HttpsURLConnection)u.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(10000); c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent","SMASH-Android/"+Game.VERSION);
            c.setRequestProperty("Accept-Encoding","identity");
            c.setRequestProperty("Accept",api?"application/vnd.github+json":"application/octet-stream");
            if(api)c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
            try {
                int status=c.getResponseCode();
                if(status==200)return c;
                if(status==301||status==302||status==303||status==307||status==308) {
                    String redirect=c.getHeaderField("Location");
                    if(redirect==null)throw new IOException("Redirecionamento inválido");
                    u=new URL(u,redirect);
                } else throw new IOException("GitHub retornou HTTP "+status);
            } catch(IOException e) {c.disconnect();throw e;}
            c.disconnect();
        }
        throw new IOException("Muitos redirecionamentos");
    }

    static boolean allowedUrl(URL u, boolean api) {
        if(!"https".equals(u.getProtocol())||u.getUserInfo()!=null||
                (u.getPort()!=-1&&u.getPort()!=443))return false;
        String host=u.getHost().toLowerCase(Locale.ROOT);
        if(api)return "api.github.com".equals(host);
        return host.equals("github.com")||host.equals("release-assets.githubusercontent.com")
            ||host.equals("objects.githubusercontent.com")||host.equals("github-releases.githubusercontent.com");
    }

    static UpdateRelease fetchLatest(String current) throws Exception {
        HttpsURLConnection c=open(API,true);
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1) {
                if(out.size()+n>MAX_JSON)throw new IOException("Resposta do GitHub grande demais");
                out.write(buf,0,n);
            }
            return parseLatest(new String(out.toByteArray(),StandardCharsets.UTF_8),current);
        } finally {c.disconnect();}
    }

    interface Status {
        boolean cancelled();
        void progress(long bytes,long total);
    }
    void download(File temp,Status status) throws Exception {
        HttpsURLConnection c=open(url,false);
        try(InputStream in=c.getInputStream();OutputStream out=new BufferedOutputStream(new FileOutputStream(temp))) {
            long declared=c.getContentLengthLong();
            if(declared>=0&&declared!=size)throw new IOException("Tamanho do APK diferente do release");
            copyVerified(in,out,status);
        } finally {c.disconnect();}
    }
    void copyVerified(InputStream in,OutputStream out,Status status) throws Exception {
        if(status.cancelled())throw new InterruptedIOException("Cancelado");
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        byte[] buf=new byte[32768]; long count=0,lastReport=0;int n;
        while((n=in.read(buf))!=-1) {
            if(status.cancelled())throw new InterruptedIOException("Cancelado");
            count+=n;
            if(count>size)throw new IOException("APK maior do que o esperado");
            md.update(buf,0,n);out.write(buf,0,n);
            long now=System.nanoTime();
            if(now-lastReport>200_000_000L||count==size){status.progress(count,size);lastReport=now;}
        }
        if(status.cancelled())throw new InterruptedIOException("Cancelado");
        if(count!=size||!hash.equals(hex(md.digest())))throw new IOException("Integridade SHA-256 inválida");
        out.flush();
    }

    boolean matchesFile(File file) throws Exception {
        if(!file.isFile()||file.length()!=size)return false;
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new BufferedInputStream(new FileInputStream(file))) {
            byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1)md.update(b,0,n);
        }
        return hash.equals(hex(md.digest()));
    }
    static String hex(byte[] b) {
        char[] out=new char[b.length*2];
        final String digits="0123456789abcdef";
        for(int i=0;i<b.length;i++){int v=b[i]&255;out[i*2]=digits.charAt(v>>>4);out[i*2+1]=digits.charAt(v&15);}
        return new String(out);
    }
}
