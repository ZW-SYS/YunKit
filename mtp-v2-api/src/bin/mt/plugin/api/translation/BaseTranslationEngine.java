package bin.mt.plugin.api.translation;

import bin.mt.plugin.api.MTPluginContext;

public abstract class BaseTranslationEngine implements TranslationEngine {
    private final Configuration configuration;
    private MTPluginContext context;

    public BaseTranslationEngine() { this(new ConfigurationBuilder().setAutoRepairFormatControlError(true).build()); }
    public BaseTranslationEngine(Configuration configuration) { this.configuration = configuration; }

    @Override public final void init(MTPluginContext context) { this.context = context; init(); }
    protected void init() { }
    @Override public MTPluginContext getContext() { return context; }
    @Override public Configuration getConfiguration() { return configuration; }
    @Override public String getLanguageDisplayName(String language) { return getContext().getLanguageNameLocalString().get(language); }
    @Override public void beforeStart() { }
    @Override public void onStart() { }
    @Override public void onFinish() { }
    @Override public void afterFinish() { }
    @Override public boolean onError(Exception e) { getContext().log(e); return false; }
}
