// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.content.Context;
import android.content.res.Resources;
import java.util.*;
import java.util.regex.*;

/**
 * Localize persisted status fragments only at presentation time. Never transform device names,
 * credentials, error class names, numerical telemetry or any Bluetooth commands.
 */
final class UiText {
  private static volatile Table table;

  private static final class Table {
    final String locale;
    final Map<String, String> translations = new HashMap<>();
    final Pattern phrases;

    Table(Resources r, String locale) {
      this.locale = locale;
      String[] source = r.getStringArray(R.array.status_source);
      String[] target = r.getStringArray(R.array.status_display);
      if (source.length != target.length) throw new IllegalStateException("Catalog length");
      StringJoiner regex = new StringJoiner("|");
      for (int i = 0; i < source.length; i++) {
        translations.put(source[i], target[i]);
        regex.add(Pattern.quote(source[i]));
      }
      phrases = Pattern.compile(regex.toString());
    }
  }

  static String local(Context c, String raw) {
    if (raw == null || raw.isEmpty()) return "";
    Resources r = c.getResources();
    String locale = r.getConfiguration().getLocales().toLanguageTags();
    Table t = table;
    if (t == null || !locale.equals(t.locale)) table = t = new Table(r, locale);
    String direct = t.translations.get(raw);
    if (direct != null) return direct;
    Matcher matcher = t.phrases.matcher(raw);
    StringBuffer out = new StringBuffer();
    while (matcher.find())
      matcher.appendReplacement(out, Matcher.quoteReplacement(t.translations.get(matcher.group())));
    matcher.appendTail(out);
    return out.toString();
  }
}
