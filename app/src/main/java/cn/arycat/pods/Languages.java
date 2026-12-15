// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.app.LocaleManager;
import android.content.Context;
import android.os.LocaleList;
import java.util.Locale;

final class Languages {
  static final String[] TAGS = {"", "zh-Hans", "zh-Hant", "en", "ja", "ko"};

  static String[] labels(Context c) {
    return new String[] {
      c.getString(R.string.system_default), "简体中文", "繁體中文", "English", "日本語", "한국어"
    };
  }

  static int current(Context c) {
    return index(c.getSystemService(LocaleManager.class).getApplicationLocales());
  }

  static int index(LocaleList locales) {
    if (locales.isEmpty()) return 0;
    Locale l = locales.get(0);
    if (l.getLanguage().equals("zh")) {
      boolean traditional =
          l.getScript().equals("Hant")
              || (l.getScript().isEmpty()
                  && java.util.Set.of("TW", "HK", "MO").contains(l.getCountry()));
      return traditional ? 2 : 1;
    }
    for (int i = 3; i < TAGS.length; i++) if (l.getLanguage().equals(TAGS[i])) return i;
    return 0;
  }

  static void select(Context c, int i) {
    if (i < 0 || i >= TAGS.length) throw new IllegalArgumentException();
    LocaleList target =
        i == 0 ? LocaleList.getEmptyLocaleList() : LocaleList.forLanguageTags(TAGS[i]);
    LocaleManager m = c.getSystemService(LocaleManager.class);
    if (!m.getApplicationLocales().equals(target)) m.setApplicationLocales(target);
  }
}
