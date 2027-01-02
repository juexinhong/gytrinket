package com.gy_mod.gy_trinket.core.defs;

import com.gy_mod.gy_trinket.core.defs.DefsManager.ParamValue;
import com.gy_mod.gy_trinket.core.defs.DefsManager.ShieldTypeOverride;
import com.gy_mod.gy_trinket.core.defs.DefsManager.SpecialMechanicOverride;
import com.gy_mod.gy_trinket.core.defs.DefsManager.TooltipRuleDef;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** One server packet and its local fallback, published together. */
record DefsClientView(
        Map<String, Boolean> shieldTypes,
        Set<String> specialMechanicItems,
        Map<String, List<String>> effectiveSets,
        List<TooltipRuleDef> tooltipRules,
        Map<String, SpecialMechanicOverride> smOverrides,
        Map<String, ShieldTypeOverride> stOverrides,
        Map<String, Map<String, Double>> shieldTypeParamDefaults,
        Map<String, Map<String, Map<String, ParamValue>>> itemMechanicValues,
        List<String> dataPackSets,
        MechanicNames names,
        DefsSnapshot base) {
}
