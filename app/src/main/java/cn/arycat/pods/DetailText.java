// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.util.Locale;
import java.util.regex.*;

/** Interprets only explicitly labelled text on the selected Bluetooth device detail page. */
final class DetailText {
  static final String[] LABELS = {
    "(?:左(?:耳机|耳|侧耳机|耳機|側耳機)?|左イヤホン|왼쪽(?: 이어버드)?|left(?: earbud| bud| ear)?)",
    "(?:右(?:耳机|耳|侧耳机|耳機|側耳機)?|右イヤホン|오른쪽(?: 이어버드)?|right(?: earbud| bud| ear)?)",
    "(?:充电(?:盒|仓)|耳机盒|充電盒|充電ケース|ケース|충전 케이스|케이스|charging case|case)",
    "(?:耳机电量|剩余电量|电池电量|电量|電量|バッテリー(?:残量)?|배터리(?: 잔량)?|battery(?: level)?)"
  };
  private static final Pattern[] READ = new Pattern[4];
  private static final Pattern PART =
      Pattern.compile(String.join("|", LABELS[0], LABELS[1], LABELS[2]), Pattern.CASE_INSENSITIVE);

  static {
    for (int i = 0; i < 4; i++)
      READ[i] =
          Pattern.compile(
              LABELS[i]
                  + "[\\s:：·,，-]*(?:(?:电量|電量|バッテリー(?:残量)?|배터리(?: 잔량)?|battery(?:"
                  + " level)?)[\\s:：]*)?([0-9]{1,3})\\s*[%％]",
              Pattern.CASE_INSENSITIVE);
  }

  static int[] levels(String row) {
    int[] result = {-1, -1, -1, -1};
    for (int i = 0; i < 4; i++) {
      if (i == 3 && PART.matcher(row).find()) continue;
      Matcher m = READ[i].matcher(row);
      if (m.find()) {
        int n = Integer.parseInt(m.group(1));
        if (n <= 100 && !m.find()) result[i] = n;
      }
    }
    return result;
  }

  static int mode(String text) {
    return switch (text.strip().toLowerCase(Locale.ROOT)) {
      case "降噪",
          "主动降噪",
          "主動降噪",
          "ノイズキャンセリング",
          "アクティブノイズキャンセリング",
          "노이즈 캔슬링",
          "액티브 노이즈 캔슬링",
          "噪声消除",
          "噪音消除",
          "noise cancellation",
          "noise cancelling",
          "active noise cancellation" ->
          2;
      case "通透",
          "通透模式",
          "環境音",
          "外部音取り込み",
          "外音取り込み",
          "주변음 듣기",
          "주변 소리 듣기",
          "环境音",
          "环境声",
          "transparency",
          "ambient sound" ->
          3;
      case "自适应",
          "自适应模式",
          "適應性",
          "自適應",
          "適応型",
          "適応型オーディオ",
          "적응형",
          "적응형 오디오",
          "自适应音频",
          "自适应降噪",
          "adaptive",
          "adaptive audio",
          "adaptive noise control" ->
          4;
      default -> 0;
    };
  }
}
