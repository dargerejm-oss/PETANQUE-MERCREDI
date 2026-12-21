package com.jmdargere.petanque;

import android.app.AlarmManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import java.util.Calendar;

/** Rappel hebdomadaire : sonne, puis ouvre l'appli qui recupere les inscriptions LINE. */
public class AlarmReceiver extends BroadcastReceiver {

    static final String PREFS = "alarm";
    static final String CHANNEL = "rappel";

    /* prochaine date : jour de la semaine (Calendar.MONDAY..), heure, minute */
    static void schedule(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent pi = pending(c);
        am.cancel(pi);
        if (!sp.getBoolean("on", false)) {
            return;
        }
        Calendar t = Calendar.getInstance();
        t.set(Calendar.DAY_OF_WEEK, sp.getInt("dow", Calendar.WEDNESDAY));
        t.set(Calendar.HOUR_OF_DAY, sp.getInt("h", 9));
        t.set(Calendar.MINUTE, sp.getInt("m", 0));
        t.set(Calendar.SECOND, 0);
        t.set(Calendar.MILLISECOND, 0);
        if (t.getTimeInMillis() <= System.currentTimeMillis() + 5000) {
            t.add(Calendar.DAY_OF_YEAR, 7);
        }
        Intent open = new Intent(c, MainActivity.class);
        PendingIntent show = PendingIntent.getActivity(c, 1, open, PendingIntent.FLAG_IMMUTABLE);
        am.setAlarmClock(new AlarmManager.AlarmClockInfo(t.getTimeInMillis(), show), pi);
    }

    static PendingIntent pending(Context c) {
        Intent i = new Intent(c, AlarmReceiver.class);
        i.setAction("com.jmdargere.petanque.RAPPEL");
        return PendingIntent.getBroadcast(c, 0, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    @Override
    public void onReceive(Context c, Intent in) {
        try {
            if (FormSync.ACTION.equals(in.getAction())) {
                FormSync.run(c);
                return;
            }
            if (Intent.ACTION_BOOT_COMPLETED.equals(in.getAction())) {
                schedule(c);
                FormSync.schedule(c);
                return;
            }
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            Uri snd = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL, "Rappel des inscriptions",
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setSound(snd, new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM).build());
                ch.enableVibration(true);
                nm.createNotificationChannel(ch);
            }
            Intent open = new Intent(c, MainActivity.class);
            open.putExtra("fetch", true);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent pi = PendingIntent.getActivity(c, 2, open,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new android.app.Notification.Builder(c, CHANNEL)
                    : new android.app.Notification.Builder(c);
            b.setSmallIcon(android.R.drawable.ic_popup_reminder)
                    .setContentTitle("PÉTANQUE MERCREDI")
                    .setContentText("C'est l'heure : récupérer les inscriptions LINE")
                    .setContentIntent(pi)
                    .setFullScreenIntent(pi, true)
                    .setAutoCancel(true)
                    .setCategory(android.app.Notification.CATEGORY_ALARM);
            if (Build.VERSION.SDK_INT < 26) {
                b.setSound(snd).setPriority(android.app.Notification.PRIORITY_HIGH);
            }
            nm.notify(42, b.build());
            try {
                c.startActivity(open);
            } catch (Exception ignored) {
            }
            schedule(c); // la semaine suivante
        } catch (Exception ignored) {
        }
    }
}
