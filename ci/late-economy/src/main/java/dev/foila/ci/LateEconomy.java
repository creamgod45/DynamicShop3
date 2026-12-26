package dev.foila.ci;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * CI 開服測試用的假經濟插件。
 * 環境變數 LATE_ECONOMY_DELAY_TICKS：0 = onEnable 裡就註冊；大於 0 = 開服後過這麼多 tick 才註冊。
 * 註冊前後各用反射問一次 DynamicShop.getEconomy()，把結果寫成 "CI-CHECK" 開頭的紀錄給 workflow 比對。
 */
public final class LateEconomy extends JavaPlugin
{
    @Override
    public void onEnable()
    {
        long delay = Long.parseLong(System.getenv().getOrDefault("LATE_ECONOMY_DELAY_TICKS", "0"));
        if (delay <= 0)
        {
            register();
            return;
        }
        getLogger().info("CI-CHECK economy will register after " + delay + " ticks");
        Bukkit.getGlobalRegionScheduler().runDelayed(this, t ->
        {
            getLogger().info("CI-CHECK before register: DynamicShop economy = " + dynamicShopEconomy());
            register();
            getLogger().info("CI-CHECK after register: DynamicShop economy = " + dynamicShopEconomy());
        }, delay);
    }

    private void register()
    {
        Economy eco = (Economy) Proxy.newProxyInstance(Economy.class.getClassLoader(), new Class<?>[]{Economy.class},
                (proxy, m, args) -> answer(proxy, m, args));
        getServer().getServicesManager().register(Economy.class, eco, this, ServicePriority.Highest);
        getLogger().info("CI-CHECK registered LateEconomy as Vault economy");
    }

    private static Object answer(Object proxy, Method m, Object[] args)
    {
        switch (m.getName())
        {
            case "getName": return "LateEconomy";
            case "isEnabled": case "hasAccount": case "has": case "createPlayerAccount": return true;
            case "hasBankSupport": return false;
            case "fractionalDigits": return 2;
            case "format": return String.valueOf(args[0]);
            case "currencyNamePlural": case "currencyNameSingular": return "coin";
            case "getBalance": return 1000.0;
            case "withdrawPlayer": case "depositPlayer":
                return new EconomyResponse((Double) args[args.length - 1], 1000.0, EconomyResponse.ResponseType.SUCCESS, null);
            case "toString": return "LateEconomy";
            case "hashCode": return 42;
            case "equals": return proxy == args[0];
            default:
                if (m.getReturnType() == EconomyResponse.class)
                    return new EconomyResponse(0, 0, EconomyResponse.ResponseType.NOT_IMPLEMENTED, "CI");
                if (m.getReturnType() == boolean.class) return false;
                if (m.getReturnType() == double.class) return 0.0;
                if (m.getReturnType() == int.class) return 0;
                return null;
        }
    }

    private static String dynamicShopEconomy()
    {
        Plugin ds = Bukkit.getPluginManager().getPlugin("DynamicShop");
        if (ds == null || !ds.isEnabled())
            return "DynamicShop not enabled";
        try
        {
            Object e = ds.getClass().getMethod("getEconomy").invoke(null);
            return e == null ? "null" : ((Economy) e).getName();
        }
        catch (ReflectiveOperationException ex)
        {
            return "error " + ex;
        }
    }
}
