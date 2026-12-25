package io.github.broken_dog.notetone.instrument;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * 持有当前生效的音色注册表快照；注入给需要读取映射的组件通过。
 */
public final class InstrumentRegistryStore implements Supplier<InstrumentRegistry> {

    private volatile InstrumentRegistry registry = InstrumentRegistry.empty();

    public void replace(InstrumentRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    @Override
    public InstrumentRegistry get() {
        return registry;
    }
}
