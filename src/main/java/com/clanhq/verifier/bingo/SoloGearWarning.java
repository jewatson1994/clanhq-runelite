package com.clanhq.verifier.bingo;

import java.util.List;
import java.util.function.IntFunction;
import java.util.stream.Collectors;

/** Local-only display snapshot. Resolve names on the client thread, never during rendering. */
public final class SoloGearWarning
{
    private final List<Integer> worn;
    private final List<Integer> carried;
    private final List<String> equipped;
    private final List<String> inventory;

    private SoloGearWarning(List<Integer> worn, List<Integer> carried, IntFunction<String> name)
    {
        this.worn = List.copyOf(worn);
        this.carried = List.copyOf(carried);
        equipped = names(worn, name);
        inventory = names(carried, name);
    }

    static SoloGearWarning update(SoloGearWarning previous, List<Integer> worn,
        List<Integer> carried, IntFunction<String> name)
    {
        if (worn.isEmpty() && carried.isEmpty()) { return null; }
        if (previous != null && previous.worn.equals(worn) && previous.carried.equals(carried))
        {
            return previous;
        }
        return new SoloGearWarning(worn, carried, name);
    }

    private static List<String> names(List<Integer> ids, IntFunction<String> name)
    {
        return ids.stream().distinct().map(id -> name.apply(id)).distinct()
            .collect(Collectors.toUnmodifiableList());
    }

    public List<String> equipped() { return equipped; }
    public List<String> inventory() { return inventory; }
}
