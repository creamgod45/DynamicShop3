package me.sat7.dynamicshop.economyhook;

import me.sat7.dynamicshop.DynamicShop;
import me.sat7.dynamicshop.constants.Constants;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServiceRegisterEvent;
import org.bukkit.event.server.ServiceUnregisterEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredServiceProvider;

import static me.sat7.dynamicshop.utilities.LangUtil.t;

/**
 * Vault 經濟提供者的取得方式（Folia 版）。
 *
 * <p>原版在 onEnable 只查一次（失敗再重試 3 次、每次 2 秒），抓不到就停用整個插件，
 * 而且訊息寫成「找不到 Vault」。經濟插件只要比 DynamicShop 晚註冊（啟用順序、資料庫晚連上、
 * 維護模式結束後才啟用經濟），商店就整個停用，要重開伺服器才會好。
 *
 * <p>這裡改成：
 * <ul>
 *   <li>Vault 插件本體接受 {@code Vault}、{@code VaultUnlocked}，以及 provides 了 Vault 的插件。</li>
 *   <li>經濟提供者隨時向 ServicesManager 取最新的（快取 + 監聽 ServiceRegisterEvent / ServiceUnregisterEvent），
 *       之後才註冊的提供者也會接上，不必重開。</li>
 *   <li>還沒有提供者時，用 Vault 貨幣的商店拒絕交易並告訴玩家；其他貨幣（經驗、PlayerPoints、Jobs）照常。</li>
 * </ul>
 *
 * <p>Folia：ServicesManager 本身是同步化的，事件可能在任何執行緒觸發；這裡只讀寫 volatile 欄位，
 * 不碰世界或實體，所以在哪個執行緒呼叫都安全。
 */
public final class VaultHook implements Listener
{
    /** 會被當成「Vault 本體」的插件名稱。 */
    public static final String[] VAULT_PLUGIN_NAMES = {"Vault", "VaultUnlocked"};

    private static volatile Economy economy;
    private static volatile String providerDescription;

    /** 找 Vault 本體：先用名稱找，再找 plugin.yml provides 裡有 Vault 的插件。沒有就回傳 null。 */
    public static Plugin findVaultPlugin(PluginManager pm)
    {
        for (String name : VAULT_PLUGIN_NAMES)
        {
            Plugin p = pm.getPlugin(name);
            if (p != null)
                return p;
        }
        for (Plugin p : pm.getPlugins())
        {
            try
            {
                for (String provided : p.getPluginMeta().getProvidedPlugins())
                {
                    if (provided.equalsIgnoreCase("Vault"))
                        return p;
                }
            }
            catch (Throwable ignored)
            {
                // 舊 API 沒有 getPluginMeta()：只靠名稱判斷
            }
        }
        return null;
    }

    /** 目前的經濟提供者；還沒有時會再向 ServicesManager 查一次，仍然沒有就回傳 null。 */
    public static Economy get()
    {
        Economy e = economy;
        return e != null ? e : refresh();
    }

    /** 向 ServicesManager 取目前優先級最高的提供者；有變動時寫一行紀錄。 */
    public static synchronized Economy refresh()
    {
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        Economy next = rsp == null ? null : rsp.getProvider();
        Economy prev = economy;
        economy = next;

        if (next != prev)
        {
            if (next != null)
            {
                providerDescription = describe(rsp);
                log(" 已接上 Vault 經濟提供者：" + providerDescription);
            }
            else if (prev != null)
            {
                log(" Vault 經濟提供者已移除（" + providerDescription + "）；用 Vault 貨幣的商店暫停交易，直到有新的提供者註冊。");
                providerDescription = null;
            }
        }
        return next;
    }

    /** 給 /dsdebug、紀錄用的說明，沒有提供者時回傳 null。 */
    public static String describeCurrent()
    {
        return get() == null ? null : providerDescription;
    }

    /**
     * 交易前用：有提供者就回傳；沒有就對玩家（或指令發送者）說「經濟系統還沒準備好」並回傳 null。
     */
    public static Economy require(CommandSender sender)
    {
        Economy e = get();
        if (e == null && sender != null)
            sender.sendMessage(DynamicShop.dsPrefix(sender) + t(sender, "ERR.ECONOMY_NOT_READY"));
        return e;
    }

    private static String describe(RegisteredServiceProvider<Economy> rsp)
    {
        String name;
        try
        {
            name = rsp.getProvider().getName();
        }
        catch (Throwable t)
        {
            name = rsp.getProvider().getClass().getName();
        }
        return name + "（插件 " + rsp.getPlugin().getName() + "，優先級 " + rsp.getPriority() + "）";
    }

    private static void log(String msg)
    {
        if (DynamicShop.console != null)
            DynamicShop.console.sendMessage(Constants.DYNAMIC_SHOP_PREFIX + msg);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onServiceRegister(ServiceRegisterEvent event)
    {
        if (event.getProvider().getService() == Economy.class)
            refresh();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onServiceUnregister(ServiceUnregisterEvent event)
    {
        if (event.getProvider().getService() == Economy.class)
            refresh();
    }
}
