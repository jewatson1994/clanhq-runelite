package com.clanhq.verifier.bingo;

import com.google.gson.JsonObject;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.client.util.Text;

/** Cumulative counters are baselines. Only deltas across witnessed completions count. */
final class DripBankPoints
{
    private static final Pattern HOMES = Pattern.compile(
        "^You have completed ([0-9,]{1,11}) contracts? with a total of ([0-9,]{1,11}) points?\\.?$",
        Pattern.CASE_INSENSITIVE);
    private static final Pattern BALANCE = Pattern.compile("^[^\\d-]*([0-9][0-9,]{0,10})[^\\d-]*$");
    private static final String[] ROLES = {"ba_attacker", "ba_collector", "ba_healer", "ba_defender"};

    private int homes = -1;
    private int contracts = -1;
    private int pest = -1;
    private boolean defending;
    private int[] waveStart;
    private boolean resultsSeen;
    private JsonObject gains = new JsonObject();

    private static int number(String text)
    {
        try { return Integer.parseInt(text.replace(",", "")); }
        catch (NumberFormatException invalid) { return -1; }
    }

    static int balance(String raw)
    {
        if (raw == null) { return -1; }
        String label = Text.removeTags(raw).toLowerCase(Locale.ROOT);
        if (label.contains("cost") || label.contains("price")) { return -1; }
        Matcher m = BALANCE.matcher(label);
        return m.matches() ? number(m.group(1)) : -1;
    }

    void chat(String raw)
    {
        if (raw == null) { return; }
        Matcher m = HOMES.matcher(Text.removeTags(raw).trim());
        if (!m.matches()) { return; }
        int count = number(m.group(1));
        int total = number(m.group(2));
        if (count <= contracts || total < 0) { return; }
        if (homes >= 0 && (contracts < 0 || count - contracts == 1))
        {
            gain("mahogany_homes", total - homes, 5);
        }
        contracts = count;
        homes = total;
    }

    void homesShop(int total)
    {
        if (total >= 0) { homes = total; }
    }

    void pestControl(boolean playing, int total)
    {
        if (playing)
        {
            defending = true;
            return;
        }
        if (total < 0) { return; }
        if (defending && pest >= 0) { gain("pest_control", total - pest, 8); }
        defending = false;
        pest = total;
    }

    void barbarianAssault(boolean playing, boolean results, int[] totals)
    {
        if (results)
        {
            if (waveStart == null) { return; }
            resultsSeen = true;
            // The widget can load a tick before the updated role counters.
            if (java.util.Arrays.equals(totals, waveStart)) { return; }
            for (int i = 0; i < ROLES.length; i++)
            {
                gain(ROLES[i], totals[i] - waveStart[i], 100);
            }
            waveStart = null;
        }
        else if (playing && (waveStart == null || resultsSeen))
        {
            resultsSeen = false;
            waveStart = totals;
        }
    }

    private void gain(String key, int amount, int cap)
    {
        if (amount > 0 && amount <= cap) { gains.addProperty(key, amount); }
    }

    JsonObject drain()
    {
        JsonObject result = gains;
        if (gains.size() > 0) { gains = new JsonObject(); }
        return result;
    }
}
