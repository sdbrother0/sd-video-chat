package com.sdvideochat.room;

import java.util.Locale;
import java.util.Map;

/**
 * Превращает имя комнаты в часть адреса: «Семья Ивановых» → «semya-ivanovykh».
 */
final class Slugs {

	static final int MAX_LENGTH = 40;

	private static final Map<Character, String> CYRILLIC = Map.ofEntries(Map.entry('а', "a"), Map.entry('б', "b"),
			Map.entry('в', "v"), Map.entry('г', "g"), Map.entry('д', "d"), Map.entry('е', "e"), Map.entry('ё', "e"),
			Map.entry('ж', "zh"), Map.entry('з', "z"), Map.entry('и', "i"), Map.entry('й', "y"), Map.entry('к', "k"),
			Map.entry('л', "l"), Map.entry('м', "m"), Map.entry('н', "n"), Map.entry('о', "o"), Map.entry('п', "p"),
			Map.entry('р', "r"), Map.entry('с', "s"), Map.entry('т', "t"), Map.entry('у', "u"), Map.entry('ф', "f"),
			Map.entry('х', "kh"), Map.entry('ц', "ts"), Map.entry('ч', "ch"), Map.entry('ш', "sh"),
			Map.entry('щ', "shch"), Map.entry('ъ', ""), Map.entry('ы', "y"), Map.entry('ь', ""), Map.entry('э', "e"),
			Map.entry('ю', "yu"), Map.entry('я', "ya"), Map.entry('і', "i"), Map.entry('ї', "yi"), Map.entry('є', "ye"),
			Map.entry('ґ', "g"));

	private Slugs() {
	}

	static String slugify(String name) {
		var sb = new StringBuilder();
		for (char c : name.toLowerCase(Locale.ROOT).toCharArray()) {
			String t = CYRILLIC.get(c);
			if (t != null) {
				sb.append(t);
			}
			else if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
				sb.append(c);
			}
			else {
				sb.append('-');
			}
		}
		String slug = sb.toString().replaceAll("-+", "-").replaceAll("^-|-$", "");
		if (slug.length() > MAX_LENGTH) {
			slug = slug.substring(0, MAX_LENGTH).replaceAll("-$", "");
		}
		return slug;
	}

}
