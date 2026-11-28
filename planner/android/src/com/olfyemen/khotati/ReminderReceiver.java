package com.olfyemen.khotati;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ReminderReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) { Native.scheduleNext(c); Native.refreshWidgets(c); }
        else if ("kh.LOG".equals(i.getAction())) Native.logFromNotification(c, i);
        else Native.fireDue(c);
    }
}
