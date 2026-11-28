package me.mimic.ttrpg.commands;

import me.mimic.lib.commands.CommandGroup;
import me.mimic.lib.commands.CommandParameter;
import me.mimic.ttrpg.TTRPG;
import me.mimic.ttrpg.core.Culture;
import me.mimic.ttrpg.core.Gender;
import me.mimic.ttrpg.core.names.NameType;
import me.mimic.ttrpg.core.skins.SkinLibrary;
import net.citizensnpcs.api.npc.NPC;
import me.mimic.ttrpg.localization.Localization;
import me.mimic.ttrpg.util.CitizensUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class CharCommand extends CommandGroup {

    public CharCommand() {
        super("char");

        newSubCommand("new")
                .playerOnly(true)
                .param(new CommandParameter("culture", CommandParameter.Type.STRING))
                .param(new CommandParameter("gender", CommandParameter.Type.STRING, "MALE"))
                // The category of the NPC's skin (citizen, soldier, noble...), the default one if left out.
                .param(new CommandParameter("category", CommandParameter.Type.STRING, ""))
                .complete((sender, args) -> {
                    if(args.length == 1) return TTRPG.getInstance().cultures.values().stream().map(Culture::getId).filter(s -> s.startsWith(args[0].toUpperCase())).toList();
                    if(args.length == 2) return Arrays.stream(Gender.values()).map(Gender::name).filter(s -> s.startsWith(args[1].toUpperCase())).toList();
                    if(args.length == 3) {
                        Gender gender = Gender.fromString(args[1]);
                        return SkinLibrary.categories(TTRPG.getInstance().cultures.get(args[0].toUpperCase()), (gender == null) ? Gender.MALE : gender)
                                .stream().map(SkinLibrary.Category::id).filter(s -> s.startsWith(args[2].toLowerCase())).toList();
                    }
                    return Collections.emptyList();
                })
                .execute(CharCommand::newCharacterWithCulture);
    }

    public static void newCharacterWithCulture(CommandSender sender, Object[] params) {
        Player player = (Player) sender;
        String cultureId = ((String) params[0]).toUpperCase();
        String genderStr = (String) params[1];
        String category = ((String) params[2]).toLowerCase();

        if(!TTRPG.getInstance().cultures.containsKey(cultureId)) {
            sender.sendMessage(Localization.CMD_CULTURE_DOESNT_EXIST.format(cultureId));
            return;
        }

        Gender gender = Gender.fromString(genderStr);
        if(gender == null) {
            sender.sendMessage(Localization.CMD_CHAR_GENDER_INVALID.format(genderStr));
            return;
        }

        Culture culture = TTRPG.getInstance().cultures.get(cultureId);
        NameType nameType = gender.getNameType();

        // A category there are no skins of (when the skins are sorted in categories) is a typo.
        List<SkinLibrary.Category> categories = SkinLibrary.categories(culture, gender);
        if(!category.isEmpty() && !categories.isEmpty() && categories.stream().noneMatch(c -> c.id().equals(category))) {
            sender.sendMessage(Localization.CMD_CHAR_CATEGORY_INVALID.format(category,
                    String.join(", ", categories.stream().map(SkinLibrary.Category::id).toList())));
            return;
        }

        // Some name managers query a web service, so the name is generated off the main thread
        // and the NPC is spawned back on it.
        Bukkit.getScheduler().runTaskAsynchronously(TTRPG.getInstance(), () -> {
            String name = culture.getNameManager().get(nameType) + " " + culture.getNameManager().get(NameType.FAMILY);
            Bukkit.getScheduler().runTask(TTRPG.getInstance(), () -> {
                if(!player.isOnline())
                    return;
                NPC npc = CitizensUtil.spawnNPC(name, player.getLocation(), culture, gender);
                player.sendMessage(Localization.CMD_CHAR_CREATED.format(name, culture.getName()));
                // Dress the new NPC for its culture and gender. Quiet if the server has no skins set up.
                SkinLibrary.pickSkinFor(npc, player, true, category.isEmpty() ? null : category, () -> {});
            });
        });
    }
}
