// Compatibility definition of MT Manager's plugin API v2 (pluginSdkVersion 2), written for YunKit from the
// public interface documentation at https://mt2.cn/guide/plugin/ so that v2 .mtp plugins compile and run.
package bin.mt.plugin.api;

import android.content.SharedPreferences;
import java.io.File;
import java.io.InputStream;

public interface MTPluginContext {
    int SDK_VERSION = 2;
    String getPluginId();
    int getPluginVersionCode();
    String getPluginVersionName();
    SharedPreferences getPreferences();
    String getLanguage();
    String getCountry();
    String getLanguageCountry();
    InputStream getAssetsAsStream(String name);
    LocalString getLocalString();
    LocalString getAssetLocalString(String name);
    LocalString getFileLocalString(File dir, String name);
    LocalString getLanguageNameLocalString();
    File getFilesDir();
    void showToast(String msg);
    void showToastL(String msg);
    void log(String msg);
    void log(String msg, Throwable e);
    void log(Throwable e);
}
