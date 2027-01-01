package bin.mt.plugin.api.preference;

import bin.mt.plugin.api.LocalString;
import bin.mt.plugin.api.MTPluginContext;

public interface PluginPreference {
    void onBuild(MTPluginContext context, Builder builder);

    interface Builder {
        void setLocalString(LocalString localString);
        void addHeader(String title);
        Text addText(String title);
        Input addInput(String title, String key);
        Switch addSwitch(String title, String key);
        List addList(String title, String key);
    }
    interface Text { Text summary(String summary); Text url(String url); }
    interface Input {
        Input defaultValue(String defaultValue);
        Input summary(String summary);
        Input valueAsSummary();
        Input inputType(int inputType);
        Input validator(Validator validator);
        interface Validator { String validate(String value); }
    }
    interface Switch {
        Switch defaultValue(boolean defaultValue);
        Switch summary(String summary);
        Switch summaryOn(String summary);
        Switch summaryOff(String summary);
    }
    interface List {
        List defaultValue(String defaultValue);
        List summary(String summary);
        Item addItem(String name, String value);
        interface Item { Item summary(String summary); Item addItem(String name, String value); }
    }
}
