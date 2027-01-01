package bin.mt.plugin.api;

import java.util.Set;

public interface LocalString {
    String getName();
    String get(String key);
    String get(String key, String languageCode);
    String getOrDefault(String key, String def);
    String getOrDefault(String key, String def, String languageCode);
    Set<String> keySet();
}
