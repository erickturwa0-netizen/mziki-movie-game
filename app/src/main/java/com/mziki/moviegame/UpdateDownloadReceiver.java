package com.mziki.moviegame;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.app.DownloadManager;
public class UpdateDownloadReceiver extends BroadcastReceiver {
 @Override public void onReceive(Context context,Intent intent) {
  if(DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction()))
   UpdateManager.onDownloadComplete(context,intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID,-1));
 }
}