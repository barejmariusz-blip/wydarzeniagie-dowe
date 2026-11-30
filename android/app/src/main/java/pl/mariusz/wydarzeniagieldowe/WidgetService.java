package pl.mariusz.wydarzeniagieldowe;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Przewijana lista wydarzeń na widgecie: nagłówki dni + wiersze. */
public class WidgetService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) { return new Factory(getApplicationContext()); }

    static final class Item {
        String day;        // nagłówek dnia (gdy != null)
        JSONObject e;
    }

    static final class Factory implements RemoteViewsFactory {
        private final Context c;
        private final List<Item> items = new ArrayList<>();
        private long now;

        Factory(Context c) { this.c = c; }

        @Override public void onCreate() { }
        @Override public void onDestroy() { items.clear(); }

        @Override
        public void onDataSetChanged() {
            items.clear();
            now = System.currentTimeMillis();
            JSONArray ev = WidgetProvider.feed(c).optJSONArray("ev");
            if (ev == null) return;
            long lastDay = Long.MIN_VALUE;
            for (int i = 0; i < ev.length(); i++) {
                JSONObject e = ev.optJSONObject(i);
                if (e == null) continue;
                long s = e.optLong("s"), end = e.optLong("e", s);
                boolean ad = e.optBoolean("ad");
                if (ad ? end <= now : end < now - 15 * WidgetProvider.MIN) continue;
                long d = ad && s < now ? WidgetProvider.dayStart(now) : WidgetProvider.dayStart(s);
                if (d != lastDay) {
                    Item h = new Item(); h.day = WidgetProvider.dayLabel(d, now); items.add(h); lastDay = d;
                }
                Item it = new Item(); it.e = e; items.add(it);
            }
        }

        @Override public int getCount() { return items.size(); }

        @Override
        public RemoteViews getViewAt(int pos) {
            if (pos >= items.size()) return null;
            Item it = items.get(pos);
            if (it.day != null) {
                RemoteViews h = new RemoteViews(c.getPackageName(), R.layout.widget_day);
                h.setTextViewText(R.id.wd_txt, it.day.toUpperCase(WidgetProvider.PL));
                return h;
            }
            JSONObject e = it.e;
            RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_row);
            long s = e.optLong("s"), end = e.optLong("e", s);
            boolean ad = e.optBoolean("ad");
            boolean live = !ad && s <= now && end + 10 * WidgetProvider.MIN > now;
            boolean past = !ad && !live && s < now;

            v.setInt(R.id.wr_bar, "setBackgroundColor", WidgetProvider.impColor(e.optString("i")));
            v.setTextViewText(R.id.wr_time, ad ? "cały\ndzień" : WidgetProvider.hm(s));
            String src = e.optString("st");
            v.setTextViewText(R.id.wr_src, src);
            v.setViewVisibility(R.id.wr_src, src.isEmpty() ? View.GONE : View.VISIBLE);
            v.setTextViewText(R.id.wr_title, WidgetProvider.title(e.optString("c"), e.optString("ti")));

            android.text.SpannableStringBuilder sub = new android.text.SpannableStringBuilder();
            WidgetProvider.colored(sub, e.optString("cat"), WidgetProvider.parseColor(e.optString("cc"), WidgetProvider.C_MUT), false);
            if (live) WidgetProvider.colored(sub, "  ▶ TERAZ", WidgetProvider.C_OK, true);
            else if (!ad && s > now && s - now < 48 * WidgetProvider.HOUR)
                WidgetProvider.colored(sub, "  za " + WidgetProvider.countdown(s - now), s - now < WidgetProvider.HOUR ? WidgetProvider.C_MD : WidgetProvider.C_TX, s - now < WidgetProvider.HOUR);
            String info = e.optString("info");
            if (!info.isEmpty()) WidgetProvider.colored(sub, "  " + info, WidgetProvider.C_MUT, false);
            v.setTextViewText(R.id.wr_sub, sub);

            int tc = past ? WidgetProvider.C_MUT : WidgetProvider.C_TX;
            v.setTextColor(R.id.wr_time, tc);
            v.setTextColor(R.id.wr_title, tc);
            v.setInt(R.id.wr_root, "setBackgroundResource", live ? R.drawable.widget_row_live : 0);

            Intent fill = new Intent().putExtra(WidgetProvider.EXTRA_EV, e.optString("k"));
            v.setOnClickFillInIntent(R.id.wr_root, fill);
            return v;
        }

        @Override public RemoteViews getLoadingView() { return null; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public long getItemId(int pos) { return pos; }
        @Override public boolean hasStableIds() { return false; }
    }
}
