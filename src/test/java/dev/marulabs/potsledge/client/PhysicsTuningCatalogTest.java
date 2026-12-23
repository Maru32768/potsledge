package dev.marulabs.potsledge.client;

import dev.marulabs.potsledge.client.PhysicsTuningCatalog.Spec;
import dev.marulabs.potsledge.physics.PhysicsParams;
import dev.marulabs.potsledge.physics.PhysicsRules;
import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PhysicsTuningCatalogTest {
    private static List<String> names(List<Spec> specs) {
        return specs.stream()
                    .map(Spec::name)
                    .toList();
    }

    @Test
    void everyParamHasExactlyOneSlider() {
        assertEquals(Arrays.stream(PhysicsParams.class.getRecordComponents())
                           .map(RecordComponent::getName)
                           .sorted()
                           .toList(),
                     names(PhysicsTuningCatalog.SPECS).stream()
                                                      .sorted()
                                                      .toList());
    }

    @Test
    void everySliderStepsAndFormatsWithinTheParamsRange() {
        for (Spec spec : PhysicsTuningCatalog.SPECS) {
            String name = spec.name();
            assertTrue(spec.step() > 0, name);
            assertEquals(PhysicsParams.min(name), spec.min(), name);
            assertEquals(PhysicsParams.max(name), spec.max(), name);
            assertFalse(String.format(Locale.ROOT, spec.format(), PhysicsParams.DEFAULT.get(name))
                              .isBlank(),
                        name);
        }
    }

    @Test
    void ownAndWorldSlidersSplitTheSpecsByOwnership() {
        assertEquals(PhysicsTuningCatalog.SPECS.stream()
                                               .filter(spec -> PhysicsRules.OWN.contains(spec.name()))
                                               .toList(),
                     PhysicsTuningCatalog.OWN_SPECS);
        assertEquals(PhysicsTuningCatalog.SPECS.stream()
                                               .filter(spec -> !PhysicsRules.OWN.contains(spec.name()))
                                               .toList(),
                     PhysicsTuningCatalog.WORLD_SPECS);
        assertEquals(PhysicsRules.OWN, Set.copyOf(names(PhysicsTuningCatalog.OWN_SPECS)));
        assertEquals(PhysicsTuningCatalog.SPECS.size(),
                     PhysicsTuningCatalog.OWN_SPECS.size() + PhysicsTuningCatalog.WORLD_SPECS.size());
    }
}
