package com.mziki.moviegame;

import android.graphics.Color;
import android.os.Bundle;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.app.DownloadManager;
import android.Manifest;
import android.content.pm.PackageManager;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

public class MainActivity extends AppCompatActivity {
    private RecyclerView recycler;
    private ProgressBar progress;
    private TextView errorText, headerTitle, headerSubtitle;
    private int logoTaps = 0;
    private long lastLogoTap = 0;
    private BroadcastReceiver updateReceiver;
    private final OkHttpClient client = new OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS).build();
    private final Map<Integer, List<MediaItem>> cache = new HashMap<>();
    private static final String PREFS = "etuza_local_admin", MEDIA_KEY = "admin_media";
    private static final String[] ENDPOINTS = {"https://itunes.apple.com/search?term=afrobeats&media=music&limit=20","https://api.tvmaze.com/shows","https://www.freetogame.com/api/games"};
    private static final String[] TITLES = {"ETUZA MUSIC","ETUZA MOVIES","ETUZA GAMES"};
    private static final int[] ACCENTS = {Color.parseColor("#F4C542"),Color.parseColor("#168BFF"),Color.parseColor("#F4C542")};

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state); setContentView(R.layout.activity_main);
        recycler=findViewById(R.id.recycler); progress=findViewById(R.id.progress); errorText=findViewById(R.id.errorText);
        headerTitle=findViewById(R.id.headerTitle); headerSubtitle=findViewById(R.id.headerSubtitle);
        recycler.setLayoutManager(new LinearLayoutManager(this)); recycler.setAdapter(new MediaAdapter(new ArrayList<>(),ACCENTS[0]));
        headerTitle.setText("ETUZA"); headerSubtitle.setText("MOVIES  •  SERIES  •  GAMES"); headerTitle.setTextColor(ACCENTS[0]);
        Button updates=findViewById(R.id.checkUpdatesButton);
        updates.setOnClickListener(v -> UpdateManager.check(this,true));
        if(android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},7401);
        UpdateManager.check(this,false);
        handleUpdateIntent(getIntent());
        headerTitle.setOnClickListener(v -> { long now=System.currentTimeMillis(); logoTaps=(now-lastLogoTap>1800)?1:logoTaps+1; lastLogoTap=now; if(logoTaps>=5){logoTaps=0;showAdminLogin();} });
        BottomNavigationView nav=findViewById(R.id.bottomNav);
        nav.setOnItemSelectedListener(item->{int index=item.getItemId()==R.id.nav_movie?1:item.getItemId()==R.id.nav_game?2:0;loadTab(index);return true;});
        loadTab(0);
    }
    @Override protected void onResume(){super.onResume();}
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);handleUpdateIntent(intent);}
    private void handleUpdateIntent(Intent intent){
        if(intent==null)return;
        String action=intent.getAction();
        if("com.mziki.moviegame.SHOW_UPDATE".equals(action))UpdateManager.showLatestUpdate(this);
        else if("com.mziki.moviegame.INSTALL_UPDATE".equals(action))UpdateManager.installPending(this);
    }
    private void showAdminLogin(){
        android.content.SharedPreferences p=getSharedPreferences(PREFS,MODE_PRIVATE); boolean setup=p.contains("user_hash");
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(40,8,40,0);
        EditText user=field("Admin username"),pass=field(setup?"Admin password":"Create password (8+ characters)");
        pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);form.addView(user);form.addView(pass);
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(setup?"ETUZA ADMIN LOGIN":"SET UP ADMIN").setView(form).setNegativeButton("Cancel",null).setPositiveButton(setup?"Login":"Create",(d,w)->{
            String u=user.getText().toString().trim(),pw=pass.getText().toString();
            if(u.isEmpty()||pw.length()<8){toast("Username and password (8+ characters) required");return;}
            if(!setup){p.edit().putString("user_hash",hash(u)).putString("pass_hash",hash(pw)).apply();showAdminDashboard();}
            else if(hash(u).equals(p.getString("user_hash",""))&&hash(pw).equals(p.getString("pass_hash","")))showAdminDashboard();
            else toast("Incorrect admin credentials");
        }).show();
    }
    private String hash(String value){try{byte[] b=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.US,"%02x",x));return s.toString();}catch(Exception e){return "";}}
    private void showAdminDashboard(){new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("ETUZA ADMIN DASHBOARD").setItems(new String[]{"Add media link","Manage saved media","Connect Telegram (MTProto)","Sign out"},(d,i)->{if(i==0)addMedia();else if(i==1)manageMedia();else if(i==2)connectTelegram();else toast("Signed out");}).show();}
    private void connectTelegram(){
        String saved=TelegramSessionStore.get(this,"session");
        String apiIdSaved=TelegramSessionStore.get(this,"api_id");
        String apiHashSaved=TelegramSessionStore.get(this,"api_hash");
        if(!saved.isEmpty()&&!apiIdSaved.isEmpty()){
            new Thread(()->{
                String status=RustEngine.nativeTelegramCheck(apiIdSaved,saved);
                runOnUiThread(()->{
                    if("CONNECTED".equals(status)){toast("Telegram admin account is connected");return;}
                    if(status.startsWith("ERROR|"))toast(status.substring(6));
                    showTelegramCredentials(apiIdSaved,apiHashSaved);
                });
            }).start();
        }else showTelegramCredentials(apiIdSaved,apiHashSaved);
    }
    private void showTelegramCredentials(String oldId,String oldHash){
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);form.setPadding(36,8,36,0);
        EditText apiId=field("Telegram API ID");apiId.setText(oldId);
        EditText apiHash=field("Telegram API Hash");apiHash.setText(oldHash);apiHash.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText phone=field("Phone number e.g. +2557XXXXXXXX");
        form.addView(apiId);form.addView(apiHash);form.addView(phone);
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("CONNECT TELEGRAM ADMIN").setMessage("Use your credentials from my.telegram.org. They are encrypted on this phone.").setView(form).setNegativeButton("Cancel",null).setPositiveButton("Send login code",(d,w)->{
            String id=apiId.getText().toString().trim(),hash=apiHash.getText().toString().trim(),number=phone.getText().toString().trim();
            if(id.isEmpty()||hash.isEmpty()||number.isEmpty()){toast("Fill API ID, API Hash and phone number");return;}
            try{TelegramSessionStore.put(this,"api_id",id);TelegramSessionStore.put(this,"api_hash",hash);}catch(Exception e){toast("Secure storage unavailable");return;}
            progress.setVisibility(View.VISIBLE);
            new Thread(()->{
                String result=RustEngine.nativeTelegramRequestCode(number,id,hash,TelegramSessionStore.get(this,"session"));
                runOnUiThread(()->{progress.setVisibility(View.GONE);if("CODE_SENT".equals(result))showTelegramCode();else toast(result.startsWith("ERROR|")?result.substring(6):result);});
            }).start();
        }).show();
    }
    private void showTelegramCode(){
        EditText code=field("Telegram login code");
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("VERIFY TELEGRAM").setMessage("Enter the code Telegram sent to your logged-in Telegram app or SMS.").setView(code).setNegativeButton("Cancel",null).setPositiveButton("Continue",(d,w)->submitTelegramCode(code.getText().toString().trim(),"")).show();
    }
    private void submitTelegramCode(String code,String password){
        progress.setVisibility(View.VISIBLE);
        new Thread(()->{
            String result=RustEngine.nativeTelegramSignIn(code,password);
            runOnUiThread(()->{
                progress.setVisibility(View.GONE);
                if(result.startsWith("SIGNED_IN|")){
                    try{TelegramSessionStore.put(this,"session",result.substring("SIGNED_IN|".length()));toast("Telegram admin connected securely");}
                    catch(Exception e){toast("Login worked, but secure session save failed");}
                }else if(result.startsWith("ERROR|TWO_FACTOR_REQUIRED")){
                    EditText pass=field("Telegram 2-Step Verification password");pass.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
                    new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("TELEGRAM 2-STEP VERIFICATION").setView(pass).setNegativeButton("Cancel",null).setPositiveButton("Verify",(d,w)->submitTelegramCode("",pass.getText().toString())).show();
                }else toast(result.startsWith("ERROR|")?result.substring(6):result);
            });
        }).start();
    }
    private EditText field(String hint){EditText e=new EditText(this);e.setSingleLine(true);e.setHint(hint);return e;}
    private void addMedia(){
        LinearLayout f=new LinearLayout(this);f.setOrientation(LinearLayout.VERTICAL);f.setPadding(36,8,36,0);
        EditText title=field("Media title"),type=field("Movie / Series / Game"),poster=field("Poster URL"),url=field("Direct media URL");
        f.addView(title);f.addView(type);f.addView(poster);f.addView(url);
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("ADD MEDIA").setView(f).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{
            if(title.getText().toString().trim().isEmpty()||url.getText().toString().trim().isEmpty()){toast("Title and URL are required");return;}
            try{android.content.SharedPreferences p=getSharedPreferences(PREFS,MODE_PRIVATE);JSONArray a=new JSONArray(p.getString(MEDIA_KEY,"[]"));JSONObject o=new JSONObject();o.put("title",title.getText().toString().trim());o.put("type",type.getText().toString().trim());o.put("poster",poster.getText().toString().trim());o.put("url",url.getText().toString().trim());a.put(o);p.edit().putString(MEDIA_KEY,a.toString()).apply();toast("Saved to this device");}catch(Exception e){toast("Save failed");}
        }).show();
    }
    private void manageMedia(){
        try{JSONArray a=new JSONArray(getSharedPreferences(PREFS,MODE_PRIVATE).getString(MEDIA_KEY,"[]"));if(a.length()==0){toast("No saved media");return;}
            String[] labels=new String[a.length()];for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);labels[i]=o.optString("title")+" • "+o.optString("type");}
            new androidx.appcompat.app.AlertDialog.Builder(this).setTitle("MEDIA — select to delete").setItems(labels,(d,index)->new androidx.appcompat.app.AlertDialog.Builder(this).setMessage("Delete "+labels[index]+"?").setNegativeButton("Cancel",null).setPositiveButton("Delete",(x,y)->{try{JSONArray old=new JSONArray(getSharedPreferences(PREFS,MODE_PRIVATE).getString(MEDIA_KEY,"[]")),out=new JSONArray();for(int j=0;j<old.length();j++)if(j!=index)out.put(old.get(j));getSharedPreferences(PREFS,MODE_PRIVATE).edit().putString(MEDIA_KEY,out.toString()).apply();toast("Deleted");}catch(Exception ignored){}}).show()).show();
        }catch(Exception e){toast("Could not read media");}
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void loadTab(int index){
        headerTitle.setText(TITLES[index]);headerSubtitle.setText("ETUZA • DISCOVER & STREAM");headerTitle.setTextColor(ACCENTS[index]);
        if(cache.containsKey(index)){showList(cache.get(index),ACCENTS[index]);return;}
        progress.setVisibility(View.VISIBLE);errorText.setVisibility(View.GONE);recycler.setVisibility(View.GONE);
        Request req=new Request.Builder().url(ENDPOINTS[index]).get().build();
        client.newCall(req).enqueue(new Callback(){
            @Override public void onFailure(@NonNull Call c,@NonNull IOException e){runOnUiThread(()->{progress.setVisibility(View.GONE);errorText.setVisibility(View.VISIBLE);errorText.setText("Failed to load:\n"+e.getMessage());});}
            @Override public void onResponse(@NonNull Call c,@NonNull Response response){try(Response r=response){if(!r.isSuccessful()){runOnUiThread(()->{progress.setVisibility(View.GONE);errorText.setVisibility(View.VISIBLE);errorText.setText("HTTP "+r.code());});return;}String body=r.body()!=null?r.body().string():"";List<MediaItem> items=parse(index,body);cache.put(index,items);runOnUiThread(()->showList(items,ACCENTS[index]));}catch(Exception e){runOnUiThread(()->{progress.setVisibility(View.GONE);errorText.setVisibility(View.VISIBLE);errorText.setText("Parse error: "+e.getMessage());});}}
        });
    }
    private void showList(List<MediaItem> items,int accent){progress.setVisibility(View.GONE);errorText.setVisibility(View.GONE);recycler.setVisibility(View.VISIBLE);recycler.setAdapter(new MediaAdapter(items,accent));}
    private List<MediaItem> parse(int index,String body){
        List<MediaItem> list=new ArrayList<>();try{
            if(index==0){JSONArray a=new JSONObject(body).optJSONArray("results");if(a==null)a=new JSONArray();for(int i=0;i<a.length();i++){JSONObject o=a.getJSONObject(i);String img=o.optString("artworkUrl100",null);if(img!=null)img=img.replace("100x100","200x200");list.add(new MediaItem(o.optString("trackName",o.optString("collectionName","Unknown")),o.optString("artistName",""),img));}}
            else if(index==1){JSONArray a=new JSONArray(body);for(int i=0;i<Math.min(25,a.length());i++){JSONObject o=a.getJSONObject(i);String img=null;JSONObject im=o.optJSONObject("image");if(im!=null)img=im.optString("medium",null);list.add(new MediaItem(o.optString("name","Unknown"),o.optString("type",""),img));}}
            else{JSONArray a=new JSONArray(body);for(int i=0;i<Math.min(30,a.length());i++){JSONObject o=a.getJSONObject(i);list.add(new MediaItem(o.optString("title","Unknown"),o.optString("genre",o.optString("platform","")),o.optString("thumbnail",null)));}}
        }catch(Exception ignored){}return list;
    }
}