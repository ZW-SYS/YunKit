package bin.mt.plugin.api.translation;

import java.io.IOException;
import java.util.List;
import bin.mt.plugin.api.MTPluginContext;

public interface TranslationEngine {
    String name();
    void init(MTPluginContext context);
    MTPluginContext getContext();
    Configuration getConfiguration();
    List<String> loadSourceLanguages();
    List<String> loadTargetLanguages(String sourceLanguage);
    String getLanguageDisplayName(String language);
    void beforeStart();
    void onStart();
    String translate(String text, String sourceLanguage, String targetLanguage) throws IOException;
    void onFinish();
    void afterFinish();
    boolean onError(Exception e);

    class ConfigurationBuilder {
        private boolean acceptTranslated, forceNotToSkipTranslated, targetLanguageMutable, autoRepairFormatControlError, disableAutoHideLanguage;
        public ConfigurationBuilder setAcceptTranslated(boolean v) { acceptTranslated = v; return this; }
        public ConfigurationBuilder setForceNotToSkipTranslated(boolean v) { forceNotToSkipTranslated = v; return this; }
        public ConfigurationBuilder setTargetLanguageMutable(boolean v) { targetLanguageMutable = v; return this; }
        public ConfigurationBuilder setAutoRepairFormatControlError(boolean v) { autoRepairFormatControlError = v; return this; }
        public ConfigurationBuilder setDisableAutoHideLanguage(boolean v) { disableAutoHideLanguage = v; return this; }
        public Configuration build() {
            return new Configuration(acceptTranslated, forceNotToSkipTranslated, targetLanguageMutable, autoRepairFormatControlError, disableAutoHideLanguage);
        }
    }

    class Configuration {
        public final boolean acceptTranslated, forceNotToSkipTranslated, targetLanguageMutable, autoRepairFormatControlError, disableAutoHideLanguage;
        Configuration(boolean a, boolean f, boolean t, boolean r, boolean d) {
            acceptTranslated = a; forceNotToSkipTranslated = f; targetLanguageMutable = t; autoRepairFormatControlError = r; disableAutoHideLanguage = d;
        }
    }
}
