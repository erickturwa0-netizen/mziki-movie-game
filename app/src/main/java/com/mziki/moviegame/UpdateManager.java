package com.mziki.moviegame;

import android.app.Activity;
import android.app.DownloadManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import androidx.appcompat.app.AlertDialog;
import okhttp3.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

public final class UpdateManager {
    private static final String RELEASE_API="https://api.github.com/repos/erickturwa0-netizen/mziki-movie-game/releases/latest";
    private static final String PREFS="etuza_updates", DOWNLOAD_ID="pending_apk_download", CHANNEL="etuza_updates_channel";
    private static final OkHttpClient HTTP=new OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).build();
    private UpdateManager(){}

    public static void check(Activity activity, boolean userInitiated){
        if(!isOnline(activity)){if(userInitiated)dialog(activity,"No internet","Connect to the internet and check again.");return;}
        Request req=new Request.Builder().url(RELEASE_API).header("Accept","application/vnd.github+json").get().build();
        HTTP.newCall(req).enqueue(new Callback(){
            @Override public void onFailure(Call c,IOException e){if(userInitiated)activity.runOnUiThread(()->{if(!activity.isFinishing())dialog(activity,"Update check failed","Could not reach GitHub. Try again when online.");});}
            @Override public void onResponse(Call c,Response response)throws IOException{
                String body=response.body()==null?"":response.body().string();boolean ok=response.isSuccessful();response.close();
                try{
                    if(!ok)throw new Exception("GitHub release unavailable");
                    JSONObject release=new JSONObject(body);String tag=release.optString("tag_name","");String latest=tag.startsWith("v")?tag.substring(1):tag;
                    if(compare(latest,BuildConfig.VERSION_NAME)<=0){if(userInitiated)activity.runOnUiThread(()->{if(!activity.isFinishing())dialog(activity,"ETUZA is up to date","You are using version "+BuildConfig.VERSION_NAME+".");});return;}
                    JSONArray assets=release.optJSONArray("assets");String apkUrl=null;
                    if(assets!=null)for(int i=0;i<assets.length();i++){JSONObject a=assets.getJSONObject(i);if(a.optString("name","").toLowerCase().endsWith(".apk")){apkUrl=a.optString("browser_download_url",null);break;}}
                    if(apkUrl==null||apkUrl.isEmpty())throw new Exception("APK asset missing");
                    String finalUrl=apkUrl;
                    activity.getSharedPreferences(PREFS,0).edit().putString("latest_update_url",finalUrl).putString("latest_update_version",latest).apply();
                    activity.runOnUiThread(()->{
                        if(activity.isFinishing())return;
                        postNotification(activity,"ETUZA update available","Version "+latest+" is ready. Open ETUZA to download and install.","com.mziki.moviegame.SHOW_UPDATE");
                        if(userInitiated||activity.hasWindowFocus())showUpdateDialog(activity,finalUrl,latest);
                    });
                }catch(Exception e){if(userInitiated)activity.runOnUiThread(()->{if(!activity.isFinishing())dialog(activity,"Update check failed","No valid APK release was found on GitHub.");});}
            }
        });
    }

    private static void showUpdateDialog(Activity a,String url,String version){
        new AlertDialog.Builder(a).setTitle("ETUZA update available").setMessage("New version "+version+" is available. Download it now? The download continues in the background.")
          .setNegativeButton("Later",null).setPositiveButton("DOWNLOAD", (d,w)->download(a,url,version)).show();
    }
    public static void showLatestUpdate(Activity a){
        android.content.SharedPreferences p=a.getSharedPreferences(PREFS,0);
        String url=p.getString("latest_update_url",null),version=p.getString("latest_update_version","new version");
        if(url!=null&&!url.isEmpty())showUpdateDialog(a,url,version==null?"new version":version);
    }
    private static void download(Activity a,String url,String version){
        try{
            DownloadManager dm=(DownloadManager)a.getSystemService(Context.DOWNLOAD_SERVICE);
            DownloadManager.Request r=new DownloadManager.Request(Uri.parse(url)).setTitle("ETUZA Downloader "+version).setDescription("Downloading update in background").setMimeType("application/vnd.android.package-archive").setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED).setDestinationInExternalFilesDir(a,Environment.DIRECTORY_DOWNLOADS,"etuza-update-"+version+".apk");
            long id=dm.enqueue(r);a.getSharedPreferences(PREFS,0).edit().putLong(DOWNLOAD_ID,id).apply();
            dialog(a,"Downloading update","ETUZA is downloading in the background. You can continue using the app.");
        }catch(Exception e){dialog(a,"Download failed","Could not start the APK download.");}
    }

    public static void onDownloadComplete(Context c,long completedId){
        long pending=c.getSharedPreferences(PREFS,0).getLong(DOWNLOAD_ID,-1);if(pending!=completedId||pending<0)return;
        DownloadManager dm=(DownloadManager)c.getSystemService(Context.DOWNLOAD_SERVICE);Uri uri=dm.getUriForDownloadedFile(completedId);
        if(uri==null){postNotification(c,"ETUZA update download failed","Please open ETUZA and try again.","com.mziki.moviegame.OPEN_UPDATE");return;}
        postNotification(c,"ETUZA update downloaded","Tap here to install ETUZA update.","com.mziki.moviegame.INSTALL_UPDATE");
    }

    public static void installPending(Activity a){
        long id=a.getSharedPreferences(PREFS,0).getLong(DOWNLOAD_ID,-1);if(id<0)return;
        DownloadManager dm=(DownloadManager)a.getSystemService(Context.DOWNLOAD_SERVICE);Uri uri=dm.getUriForDownloadedFile(id);if(uri==null)return;
        if(Build.VERSION.SDK_INT>=26&&!a.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(a).setTitle("Allow installation").setMessage("Allow ETUZA to install updates from this source in Android settings.").setPositiveButton("Open settings",(d,w)->a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+a.getPackageName())))).setNegativeButton("Later",null).show();return;
        }
        a.getSharedPreferences(PREFS,0).edit().remove(DOWNLOAD_ID).apply();
        Intent i=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        a.startActivity(i);
    }

    public static void postNotification(Context c,String title,String message,String action){
        createChannel(c);
        Intent i=new Intent(c,MainActivity.class);i.setAction(action);i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi=PendingIntent.getActivity(c,action.hashCode(),i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(c,CHANNEL):new Notification.Builder(c);
        b.setSmallIcon(c.getApplicationInfo().icon).setContentTitle(title).setContentText(message).setStyle(new Notification.BigTextStyle().bigText(message)).setAutoCancel(true).setContentIntent(pi);
        ((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(7402,b.build());
    }
    private static void createChannel(Context c){if(Build.VERSION.SDK_INT>=26){NotificationChannel ch=new NotificationChannel(CHANNEL,"ETUZA updates",NotificationManager.IMPORTANCE_HIGH);ch.setDescription("New app versions and installation status");((NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).createNotificationChannel(ch);}}
    private static boolean isOnline(Context c){try{android.net.ConnectivityManager cm=(android.net.ConnectivityManager)c.getSystemService(Context.CONNECTIVITY_SERVICE);android.net.Network n=cm.getActiveNetwork();return n!=null&&cm.getNetworkCapabilities(n)!=null&&cm.getNetworkCapabilities(n).hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);}catch(Exception e){return false;}}
    private static int compare(String a,String b){String[]x=a.split("[.-]"),y=b.split("[.-]");for(int i=0;i<Math.max(x.length,y.length);i++){int p=i<x.length?num(x[i]):0,q=i<y.length?num(y[i]):0;if(p!=q)return Integer.compare(p,q);}return 0;}
    private static int num(String s){try{return Integer.parseInt(s.replaceAll("[^0-9].*$",""));}catch(Exception e){return 0;}}
    private static void dialog(Activity a,String title,String msg){new AlertDialog.Builder(a).setTitle(title).setMessage(msg).setPositiveButton("OK",null).show();}
}
