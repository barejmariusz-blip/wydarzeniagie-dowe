package pl.mariusz.wydarzeniagieldowe;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * Widget na ekranie głównym. Dane (już przefiltrowane wg ustawień apki) przysyła strona przez Android.widget(json),
 * widget tylko je rysuje i co minutę przelicza odliczanie (alarm bez budzenia telefonu).
 */
public class WidgetProvider extends AppWidgetProvider {

    static final String ACTION_TICK = "pl.mariusz.wydarzeniagieldowe.WIDGET_TICK";
    static final String ACTION_REFRESH = "pl.mariusz.wydarzeniagieldowe.WIDGET_REFRESH";
    static final String EXTRA_EV = "ev";

    static final int C_TX = 0xFFE8EBF2, C_MUT = 0xFF8A93A8, C_OK = 0xFF4CD6A0, C_HI = 0xFFFF5C6C, C_MD = 0xFFFFA94D, C_ACC = 0xFF4C9BFF;
    static final long MIN = 60_000L, HOUR = 60 * MIN, DAY = 24 * HOUR;

    static final Locale PL = new Locale("pl", "PL");

    /* ---------- dane ---------- */

    static void push(Context c, String json) {
        Alarms.prefs(c).edit().putString("widget", json == null ? "" : json).remove("wRefresh").apply();
        updateAll(c);
    }

    static JSONObject feed(Context c) {
        try { return new JSONObject(Alarms.prefs(c).getString("widget", "{}")); }
        catch (Exception e) { return new JSONObject(); }
    }

    static int[] ids(Context c) {
        return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c, WidgetProvider.class));
    }

    static void updateAll(Context c) {
        int[] ids = ids(c);
        if (ids.length == 0) { cancelTick(c); return; }
        AppWidgetManager m = AppWidgetManager.getInstance(c);
        for (int id : ids) m.updateAppWidget(id, safeBuild(c, id));
        try { m.notifyAppWidgetViewDataChanged(ids, R.id.w_list); } catch (Throwable ignored) { }
        try { scheduleTick(c); } catch (Throwable ignored) { }
    }

    /* ---------- cykl życia ---------- */

    @Override
    public void onUpdate(Context c, AppWidgetManager m, int[] ids) { updateAll(c); }

    @Override
    public void onEnabled(Context c) { updateAll(c); }

    @Override
    public void onDisabled(Context c) { cancelTick(c); }

    @Override
    public void onReceive(Context c, Intent i) {
        try { receive(c, i); } catch (Throwable ignored) { }
    }

    private void receive(Context c, Intent i) {
        String a = i.getAction();
        if (ACTION_TICK.equals(a)) { updateAll(c); return; }
        if (ACTION_REFRESH.equals(a)) {
            Alarms.prefs(c).edit().putLong("wRefresh", System.currentTimeMillis()).apply();
            updateAll(c);
            SyncJob.runNow(c);
            return;
        }
        super.onReceive(c, i);
    }

    /* ---------- odliczanie co minutę ---------- */

    private static PendingIntent tickIntent(Context c) {
        Intent i = new Intent(c, WidgetProvider.class).setAction(ACTION_TICK);
        return PendingIntent.getBroadcast(c, 7100, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void scheduleTick(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        long now = System.currentTimeMillis(), next = (now / MIN + 1) * MIN + 500;
        // RTC (bez _WAKEUP): przy zgaszonym ekranie nie budzi telefonu, odświeża się przy jego włączeniu
        am.setWindow(AlarmManager.RTC, next, 10_000L, tickIntent(c));
    }

    static void cancelTick(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(tickIntent(c));
    }

    /* ---------- rysowanie ---------- */

    static PendingIntent openApp(Context c, String evKey, int req) {
        Intent i = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (evKey != null) { i.putExtra(EXTRA_EV, evKey); i.setData(Uri.parse("wg://ev/" + Uri.encode(evKey))); }
        return PendingIntent.getActivity(c, req, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Błąd po stronie apki pokazuje się na widgecie zamiast „Nie można wczytać widżetu”. */
    static RemoteViews safeBuild(Context c, int id) {
        try { return build(c, id); }
        catch (Throwable t) {
            RemoteViews e = new RemoteViews(c.getPackageName(), R.layout.widget_error);
            e.setTextViewText(R.id.we_txt, "Błąd widgetu:\n" + t);
            return e;
        }
    }

    static RemoteViews build(Context c, int id) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        JSONObject f = feed(c);
        long now = System.currentTimeMillis();

        // nagłówek
        long refreshing = Alarms.prefs(c).getLong("wRefresh", 0);
        long sync = f.optLong("sync", 0);
        String st = refreshing > 0 && now - refreshing < 3 * MIN ? "odświeżam…"
                : sync > 0 ? "sync " + hm(sync) + (now - sync > DAY ? " (" + dayLabel(sync, now).toLowerCase(PL) + ")" : "")
                : "otwórz apkę, by pobrać dane";
        v.setTextViewText(R.id.w_sync, st);
        v.setOnClickPendingIntent(R.id.w_head, openApp(c, null, 7200));
        Intent r = new Intent(c, WidgetProvider.class).setAction(ACTION_REFRESH);
        v.setOnClickPendingIntent(R.id.w_refresh, PendingIntent.getBroadcast(c, 7101, r, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));

        // najbliższe ważne: z listy, bo zapisany "next" mógł już minąć
        JSONObject n = nextHigh(f, now);
        if (n != null) {
            long s = n.optLong("s");
            v.setViewVisibility(R.id.w_next, View.VISIBLE);
            String src = n.optString("st");
            v.setTextViewText(R.id.w_next_lbl, "NAJBLIŻSZE WAŻNE · " + dayLabel(s, now).toLowerCase(PL) + " " + hm(s) + (src.isEmpty() ? "" : "  (" + src + ")"));
            if (s - now < DAY) {
                v.setViewVisibility(R.id.w_next_cd, View.VISIBLE);
                v.setViewVisibility(R.id.w_next_days, View.GONE);
                v.setChronometer(R.id.w_next_cd, SystemClock.elapsedRealtime() + (s - now), null, true);
                v.setChronometerCountDown(R.id.w_next_cd, true);
            } else {
                v.setViewVisibility(R.id.w_next_cd, View.GONE);
                v.setViewVisibility(R.id.w_next_days, View.VISIBLE);
                v.setTextViewText(R.id.w_next_days, "za " + countdown(s - now));
            }
            v.setTextViewText(R.id.w_next_title, title(n.optString("c"), n.optString("ti")));
            v.setOnClickPendingIntent(R.id.w_next, openApp(c, n.optString("k"), 7201));
        } else {
            v.setViewVisibility(R.id.w_next, View.GONE);
        }

        // analiza rynku
        JSONObject ana = f.optJSONObject("ana");
        CharSequence sent = ana == null ? null : sentiment(ana);
        CharSequence trend = ana == null ? null : trends(ana, f.optJSONArray("tfs"));
        v.setViewVisibility(R.id.w_ana, sent == null && trend == null ? View.GONE : View.VISIBLE);
        if (sent != null) v.setTextViewText(R.id.w_sent, sent);
        v.setViewVisibility(R.id.w_sent, sent == null ? View.GONE : View.VISIBLE);
        if (trend != null) v.setTextViewText(R.id.w_trend, trend);
        v.setViewVisibility(R.id.w_trend, trend == null ? View.GONE : View.VISIBLE);
        v.setOnClickPendingIntent(R.id.w_ana, openApp(c, null, 7202));

        // lista
        Intent svc = new Intent(c, WidgetService.class).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        svc.setData(Uri.parse(svc.toUri(Intent.URI_INTENT_SCHEME)));
        v.setRemoteAdapter(R.id.w_list, svc);
        v.setEmptyView(R.id.w_list, R.id.w_empty);
        Intent tpl = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int mut = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        v.setPendingIntentTemplate(R.id.w_list, PendingIntent.getActivity(c, 7203, tpl, PendingIntent.FLAG_UPDATE_CURRENT | mut));
        return v;
    }

    static JSONObject nextHigh(JSONObject f, long now) {
        JSONArray ev = f.optJSONArray("ev");
        if (ev == null) return null;
        for (int i = 0; i < ev.length(); i++) {
            JSONObject e = ev.optJSONObject(i);
            if (e != null && !e.optBoolean("ad") && "high".equals(e.optString("i")) && e.optLong("s") > now) return e;
        }
        return null;
    }

    static CharSequence sentiment(JSONObject a) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        JSONObject e = a.optJSONObject("euwax"), g = a.optJSONObject("fg"), x = a.optJSONObject("vix");
        if (e != null) {
            double val = e.optDouble("v");
            label(b, "EUWAX ");
            colored(b, (val > 0 ? "+" : "") + num(val, 1), val < -10 ? C_HI : val > 10 ? C_OK : C_TX, true);
            small(b, " " + hm(e.optLong("t")));
        }
        if (g != null) {
            double s = g.optDouble("s");
            sep(b); label(b, "F&G ");
            colored(b, String.valueOf(Math.round(s)), s < 45 ? C_HI : s < 55 ? C_MUT : C_OK, true);
            small(b, " " + g.optString("r"));
        }
        if (x != null) {
            double val = x.optDouble("v");
            sep(b); label(b, "VIX ");
            colored(b, num(val, 2), val < 15 ? C_OK : val < 20 ? C_MUT : val < 30 ? C_MD : C_HI, true);
            small(b, " " + x.optString("r"));
        }
        return b.length() == 0 ? null : b;
    }

    static CharSequence trends(JSONObject a, JSONArray tfs) {
        JSONArray inst = a.optJSONArray("inst");
        if (inst == null || inst.length() == 0) return null;
        SpannableStringBuilder b = new SpannableStringBuilder();
        b.append(pad("", 11));
        if (tfs != null) for (int i = 0; i < tfs.length(); i++) small(b, pad(tfs.optString(i), 4));
        boolean any = false;
        for (int k = 0; k < inst.length(); k++) {
            JSONObject r = inst.optJSONObject(k);
            if (r == null) continue;
            b.append('\n');
            colored(b, pad(r.optString("n"), 11), C_TX, false);
            JSONArray d = r.optJSONArray("tf");
            int up = 0, dn = 0, n = d == null ? 0 : d.length();
            for (int i = 0; i < n; i++) {
                int dir = d.optInt(i);
                if (dir > 0) up++; else if (dir < 0) dn++;
                colored(b, pad(dir > 0 ? "▲" : dir < 0 ? "▼" : "–", 4), dir > 0 ? C_OK : dir < 0 ? C_HI : C_MUT, true);
                if (dir != 0) any = true;
            }
            if (!r.isNull("p")) small(b, " " + num(r.optDouble("p"), 1));
            if (n > 0 && up == n) colored(b, " ●", C_OK, true);
            else if (n > 0 && dn == n) colored(b, " ●", C_HI, true);
        }
        long t = a.optLong("t");
        if (t > 0) { b.append('\n'); small(b, "analiza " + hm(t) + " · ● wszystkie interwały zgodne"); }
        return any ? b : null;
    }

    /* ---------- formatowanie ---------- */

    static String hm(long t) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(t);
        return String.format(Locale.ROOT, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }

    static long dayStart(long t) {
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(t);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    static final String[] DN = {"niedz.", "pon.", "wt.", "śr.", "czw.", "pt.", "sob."};
    static final String[] MN = {"stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca", "lipca", "sierpnia", "września", "października", "listopada", "grudnia"};

    static String dayLabel(long t, long now) {
        long d = Math.round((dayStart(t) - dayStart(now)) / (double) DAY);
        if (d == 0) return "Dziś";
        if (d == 1) return "Jutro";
        if (d == -1) return "Wczoraj";
        Calendar c = Calendar.getInstance(); c.setTimeInMillis(t);
        return DN[c.get(Calendar.DAY_OF_WEEK) - 1] + " " + c.get(Calendar.DAY_OF_MONTH) + " " + MN[c.get(Calendar.MONTH)];
    }

    static String countdown(long ms) {
        long m = Math.max(0, Math.round(ms / (double) MIN));
        if (m < 60) return m + " min";
        long h = m / 60;
        return h < 48 ? h + " h " + (m % 60) + " min" : Math.round(h / 24.0) + " dni";
    }

    static String num(double v, int d) {
        NumberFormat f = NumberFormat.getNumberInstance(PL);
        f.setMinimumFractionDigits(d); f.setMaximumFractionDigits(d);
        return f.format(v);
    }

    static int impColor(String imp) {
        switch (imp) {
            case "high": return C_HI;
            case "med": return C_MD;
            case "low": return 0xFFFFD25B;
            default: return 0xFF5A6378;
        }
    }

    static int parseColor(String s, int def) {
        try { return Color.parseColor(s); } catch (Exception e) { return def; }
    }

    static CharSequence title(String ccy, String t) {
        SpannableStringBuilder b = new SpannableStringBuilder();
        if (ccy != null && !ccy.isEmpty()) colored(b, ccy + "  ", C_ACC, true);
        b.append(t);
        return b;
    }

    private static String pad(String s, int n) {
        if (s.length() >= n) return s.substring(0, n - 1) + " ";
        StringBuilder b = new StringBuilder(s);
        while (b.length() < n) b.append(' ');
        return b.toString();
    }

    private static void sep(SpannableStringBuilder b) { if (b.length() > 0) colored(b, "  ·  ", C_MUT, false); }

    private static void label(SpannableStringBuilder b, String s) { colored(b, s, C_MUT, false); }

    private static void small(SpannableStringBuilder b, String s) {
        int st = b.length(); b.append(s);
        b.setSpan(new ForegroundColorSpan(C_MUT), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new RelativeSizeSpan(0.85f), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    static void colored(SpannableStringBuilder b, String s, int color, boolean bold) {
        int st = b.length(); b.append(s);
        b.setSpan(new ForegroundColorSpan(color), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (bold) b.setSpan(new StyleSpan(Typeface.BOLD), st, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }
}
