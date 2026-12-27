package dev.corpseutilities;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Corpse Utilities: server-side /corpse tp, /corpse summon and /corpse locate
 * for Corpse by henkelmax (NeoForge 1.21.1). No client-only code: the mod is
 * safe on a dedicated server and players never need it installed.
 */
@Mod(CorpseUtilities.MODID)
public final class CorpseUtilities {
    public static final String MODID = "corpseutilities";
    public static final Logger LOGGER = LogManager.getLogger(MODID);

    private final CorpseOperationService operations;

    public CorpseUtilities(IEventBus modBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);

        this.operations = new CorpseOperationService();

        NeoForge.EVENT_BUS.register(new CorpseEventHandler(operations));
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        CorpseCommands.register(event.getDispatcher(), operations);
    }
}
