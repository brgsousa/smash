package com.bruno.smash;

import org.json.JSONObject;
import org.json.JSONArray;
import java.io.*;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import javax.net.ssl.HttpsURLConnection;
import java.security.cert.Certificate;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;

/** Teste JVM do seletor de releases, transporte/digest e resposta real do GitHub.
 * org.json é fornecido pelo Android no app. Use o JAR do mesmo API apenas no teste. */
public final class UpdateReleaseRegression {
    static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);}
    interface Checked { void run()throws Exception; }
    static void rejects(Checked fn,String label)throws Exception{
        try{fn.run();}catch(Exception e){return;}throw new AssertionError(label);
    }
    static String fixture(String version,byte[] data)throws Exception {
        String tag="v"+version, name="smash-"+tag+".apk";
        JSONObject asset=new JSONObject().put("name",name).put("state","uploaded")
            .put("size",data.length).put("digest","sha256:"+UpdateRelease.hex(MessageDigest.getInstance("SHA-256").digest(data)))
            .put("browser_download_url",UpdateRelease.DOWNLOAD+tag+"/"+name);
        return new JSONObject().put("tag_name",tag).put("draft",false).put("prerelease",false)
            .put("assets",new JSONArray().put(asset)).toString();
    }
    static final UpdateRelease.Status STATUS=new UpdateRelease.Status(){
        public boolean cancelled(){return false;}
        public void progress(long b,long total){check(b<=total,"progresso válido");}
    };
    // Exercita fetchLatest/download e o redirecionamento HTTP usando os bytes
    // reais do release público em um transporte de teste. Não desabilita TLS no app.
    static void transportFixture(String json, byte[] apk)throws Exception {
        final String cdn="https://release-assets.githubusercontent.com/fixture.apk";
        final boolean[] malicious={false};
        URL.setURLStreamHandlerFactory(protocol->"https".equals(protocol)?new URLStreamHandler(){
            @Override protected URLConnection openConnection(URL url) {
                return new HttpsURLConnection(url) {
                    boolean api=url.toString().equals(UpdateRelease.API);
                    boolean asset=url.toString().equals(cdn);
                    @Override public void connect(){}
                    @Override public void disconnect(){}
                    @Override public boolean usingProxy(){return false;}
                    @Override public int getResponseCode(){return api||asset?200:302;}
                    @Override public String getHeaderField(String name){
                        return "Location".equalsIgnoreCase(name)&&!api&&!asset?
                            (malicious[0]?"https://example.com/falso.apk":cdn):null;
                    }
                    @Override public long getContentLengthLong(){return asset?apk.length:-1;}
                    @Override public InputStream getInputStream(){return new ByteArrayInputStream(api?json.getBytes(java.nio.charset.StandardCharsets.UTF_8):apk);}
                    @Override public String getCipherSuite(){return "fixture";}
                    @Override public Certificate[] getLocalCertificates(){return null;}
                    @Override public Certificate[] getServerCertificates(){return null;}
                };
            }
        }:null);
        UpdateRelease fetched=UpdateRelease.fetchLatest("0.1");
        File temp=File.createTempFile("smash-updater-fixture", ".apk");
        try {
            fetched.download(temp,STATUS);
            check(fetched.matchesFile(temp),"download e redirecionamento válidos");
            malicious[0]=true;
            rejects(()->fetched.download(temp,STATUS),"redirecionamento para host alheio bloqueado");
        }finally{temp.delete();}
        System.out.println("OK - fluxo HTTP simulado com metadados e bytes reais do release");
    }
    public static void main(String[] args)throws Exception {
        check(UpdateRelease.compareVersions("3.10","3.9")>0,"comparação numérica");
        check(UpdateRelease.compareVersions("4.0","3.99")>0,"major");
        check(UpdateRelease.compareVersions("3.2.0","3.2")==0,"equivalência");
        rejects(()->UpdateRelease.compareVersions("3.2-beta","3.2"),"não aceitar pré-versões");
        byte[] data="apk-demo-123".getBytes("UTF-8");
        String json=fixture("3.10",data);
        UpdateRelease r=UpdateRelease.parseLatest(json,"3.9");
        check(r!=null&&r.version.equals("3.10")&&r.size==data.length,"release válido");
        check(UpdateRelease.parseLatest(json,"3.10")==null,"não atualizar mesma versão");
        check(UpdateRelease.parseLatest(json,"4.0")==null,"não baixar versão anterior");
        JSONObject bad=new JSONObject(json).put("draft",true);
        check(UpdateRelease.parseLatest(bad.toString(),"3.9")==null,"não oferecer rascunho");
        bad=new JSONObject(json).put("prerelease",true);
        check(UpdateRelease.parseLatest(bad.toString(),"3.9")==null,"não oferecer beta");
        final JSONObject wrongUrl=new JSONObject(json);
        wrongUrl.getJSONArray("assets").getJSONObject(0).put("browser_download_url","https://example.com/falso.apk");
        rejects(()->UpdateRelease.parseLatest(wrongUrl.toString(),"3.9"),"bloqueia URL alheia");
        final JSONObject noHash=new JSONObject(json);
        noHash.getJSONArray("assets").getJSONObject(0).remove("digest");
        rejects(()->UpdateRelease.parseLatest(noHash.toString(),"3.9"),"exige hash publicado");
        final JSONObject huge=new JSONObject(json);
        huge.getJSONArray("assets").getJSONObject(0).put("size",UpdateRelease.MAX_APK+1);
        rejects(()->UpdateRelease.parseLatest(huge.toString(),"3.9"),"limite de tamanho");
        check(!UpdateRelease.allowedUrl(new URL("http://github.com/a"),false),"não seguir HTTP");
        check(!UpdateRelease.allowedUrl(new URL("https://github.com.example.com/a"),false),"não aceitar domínio falso");
        check(!UpdateRelease.allowedUrl(new URL("https://abc@github.com/a"),false),"não aceitar credenciais em URL");
        check(!UpdateRelease.allowedUrl(new URL("https://github.com:1234/a"),false),"não aceitar porta alternativa");
        check(UpdateRelease.allowedUrl(new URL("https://release-assets.githubusercontent.com/a"),false),"CDN oficial");
        ByteArrayOutputStream o=new ByteArrayOutputStream();
        r.copyVerified(new ByteArrayInputStream(data),o,STATUS);
        check(Arrays.equals(data,o.toByteArray()),"cópia íntegra");
        byte[] modified=data.clone();modified[2]^=1;
        rejects(()->r.copyVerified(new ByteArrayInputStream(modified),new ByteArrayOutputStream(),STATUS),"digest errado");
        rejects(()->r.copyVerified(new ByteArrayInputStream(Arrays.copyOf(data,data.length-1)),new ByteArrayOutputStream(),STATUS),"download incompleto");
        rejects(()->r.copyVerified(new ByteArrayInputStream(Arrays.copyOf(data,data.length+1)),new ByteArrayOutputStream(),STATUS),"download excede tamanho");
        rejects(()->r.copyVerified(new ByteArrayInputStream(data),new ByteArrayOutputStream(),new UpdateRelease.Status(){
            public boolean cancelled(){return true;}
            public void progress(long b,long t){}
        }),"cancelamento");
        if(args.length>=2){
            String live=new String(Files.readAllBytes(new File(args[0]).toPath()),"UTF-8");
            UpdateRelease published=UpdateRelease.parseLatest(live,"0.1");
            check(published!=null&&published.matchesFile(new File(args[1])),"metadados e hash do APK publicado de verdade");
            check(UpdateRelease.parseLatest(live,published.version)==null,"release atual não gera oferta");
            System.out.println("OK - release público "+published.tag+", APK SHA-256 verificado");
            if(args.length<3)transportFixture(live,Files.readAllBytes(new File(args[1]).toPath()));
        }
        if(args.length>=3&&"--live".equals(args[2])){
            UpdateRelease fetched=UpdateRelease.fetchLatest("0.1");
            File temp=File.createTempFile("smash-test", ".apk");
            try{fetched.download(temp,STATUS);check(fetched.matchesFile(temp),"HTTPS real e redirecionamentos");}
            finally{temp.delete();}
            System.out.println("OK - consulta HTTPS e download Java reais");
        }
        System.out.println("OK - seleção de versões, URLs, limite, cancelamento e integridade");
    }
}
