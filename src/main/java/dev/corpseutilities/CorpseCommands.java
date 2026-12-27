package dev.corpseutilities;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

public final class CorpseCommands {
    private CorpseCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, CorpseOperationService service) {
        CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("corpse");
        if (root == null) {
            root = dispatcher.register(Commands.literal("corpse").executes(context -> {
                context.getSource().sendSuccess(() -> Messages.text("help"), false);
                return 1;
            }));
        }
        add(root, "tp", CorpseOperationService.Operation.TELEPORT, service);
        add(root, "summon", CorpseOperationService.Operation.SUMMON, service);
        add(root, "locate", CorpseOperationService.Operation.LOCATE, service);
    }

    private static void add(CommandNode<CommandSourceStack> root, String name,
                            CorpseOperationService.Operation operation, CorpseOperationService service) {
        if (root.getChild(name) != null) {
            CorpseUtilities.LOGGER.warn("Not replacing existing /corpse {} command", name);
            return;
        }
        root.addChild(Commands.literal(name).executes(context -> {
            if (!(context.getSource().getEntity() instanceof ServerPlayer player)) {
                context.getSource().sendFailure(Messages.text("players_only"));
                return 0;
            }
            return service.request(player, operation);
        }).build());
    }
}
