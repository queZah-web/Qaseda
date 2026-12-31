// Qaseda Wing Loom: weaves back pieces and paints flags on real elytra.
import { world, system, ItemStack, EquipmentSlot, GameMode } from "@minecraft/server";
import { ActionFormData } from "@minecraft/server-ui";
import { PIECES, FLAGS } from "./config.js";

const PROPERTY = "qaseda:elytra_flag"; // on the player (read by the resource pack) and on the item
const NAMED = "qaseda:named";
const LORE = "§r§7Flag: ";
const ELYTRA = "minecraft:elytra";
const PIECE_IDS = new Set(PIECES.map((p) => p.id));

const bag = (player) => player.getComponent("minecraft:inventory").container;
const gear = (player) => player.getComponent("minecraft:equippable");
const isCreative = (player) => player.getGameMode() === GameMode.Creative;
const costText = (cost) => cost.map((c) => `${c.n} ${c.label}`).join(" + ");

function count(container, id) {
  let n = 0;
  for (let i = 0; i < container.size; i++) {
    const item = container.getItem(i);
    if (item?.typeId === id) n += item.amount;
  }
  return n;
}

function take(container, id, n) {
  for (let i = 0; i < container.size && n > 0; i++) {
    const item = container.getItem(i);
    if (item?.typeId !== id) continue;
    const used = Math.min(n, item.amount);
    n -= used;
    if (used === item.amount) container.setItem(i, undefined);
    else {
      item.amount -= used;
      container.setItem(i, item);
    }
  }
}

/** Takes the whole cost, or takes nothing and tells the player what is missing. */
function pay(player, cost) {
  if (isCreative(player)) return true;
  const container = bag(player);
  const missing = cost
    .map((c) => ({ ...c, n: c.n - count(container, c.id) }))
    .filter((c) => c.n > 0);
  if (missing.length) {
    player.sendMessage(`§cYou still need: ${costText(missing)}`);
    player.playSound("note.bass");
    return false;
  }
  for (const c of cost) take(container, c.id, c.n);
  return true;
}

function weave(player, piece) {
  if (!pay(player, piece.cost)) return;
  const left = bag(player).addItem(new ItemStack(piece.id, 1));
  if (left) player.dimension.spawnItem(left, player.location);
  player.playSound("ui.loom.take_result");
  player.sendMessage(`§aWoven: ${piece.name}. §7Use it, or put it in your off hand, to wear it.`);
}

/** The elytra to paint: held first, then worn, then the first one carried. */
function findElytra(player) {
  const container = bag(player);
  const slot = (i) => ({ item: container.getItem(i), save: (item) => container.setItem(i, item) });
  const held = slot(player.selectedSlotIndex);
  if (held.item?.typeId === ELYTRA) return held;
  const worn = gear(player).getEquipment(EquipmentSlot.Chest);
  if (worn?.typeId === ELYTRA) return { item: worn, save: (item) => gear(player).setEquipment(EquipmentSlot.Chest, item) };
  for (let i = 0; i < container.size; i++) {
    const found = slot(i);
    if (found.item?.typeId === ELYTRA) return found;
  }
}

/** index 0 restores the plain look. Editing the same stack keeps enchantments and wear. */
function paint(player, index) {
  const found = findElytra(player);
  if (!found) {
    player.sendMessage("§cYou need an elytra: hold it, wear it or carry it.");
    player.playSound("note.bass");
    return;
  }
  const { item, save } = found;
  const flag = FLAGS[index - 1];
  if ((item.getDynamicProperty(PROPERTY) ?? 0) === index) {
    player.sendMessage("§eThat elytra already looks like this.");
    return;
  }
  if (flag && !pay(player, flag.cost)) return;
  const lore = item.getLore().filter((line) => !line.startsWith(LORE));
  item.setDynamicProperty(PROPERTY, flag ? index : undefined);
  item.setLore(flag ? [...lore, LORE + flag.name] : lore);
  if (!item.nameTag || item.getDynamicProperty(NAMED)) { // never replace an anvil name
    item.nameTag = flag ? `§r§f${flag.name} Elytra` : undefined;
    item.setDynamicProperty(NAMED, flag ? true : undefined);
  }
  save(item);
  player.playSound("ui.loom.take_result");
  player.sendMessage(flag ? `§aElytra painted: ${flag.name}` : "§aElytra restored to its plain look.");
}

async function choose(player, title, body, buttons) {
  const form = new ActionFormData().title(title).body(body);
  for (const b of buttons) form.button(b.text, b.icon);
  const answer = await form.show(player);
  if (answer.canceled || answer.selection === undefined || !player.isValid) return;
  await buttons[answer.selection].run();
}

const button = (entry, run) => ({ text: `${entry.name}\n§8${costText(entry.cost)}`, icon: entry.icon, run });

function openLoom(player) {
  return choose(player, "Wing Loom", "What would you like to weave?", [
    { text: "Back pieces\n§8Worn in the off hand", icon: PIECES[0].icon, run: () =>
      choose(player, "Back pieces", "Choose a shape.", PIECES.map((p) => button(p, () => weave(player, p)))) },
    { text: "Elytra flags\n§8Paint your elytra", icon: FLAGS[0].icon, run: () =>
      choose(player, "Elytra flags", "Choose a flag. Your elytra keeps its enchantments and still flies.", [
        ...FLAGS.map((f, i) => button(f, () => paint(player, i + 1))),
        { text: "Plain elytra\n§8Free", icon: "textures/items/elytra", run: () => paint(player, 0) },
      ]) },
  ]);
}

system.beforeEvents.startup.subscribe(({ blockComponentRegistry }) => {
  blockComponentRegistry.registerCustomComponent("qaseda:loom", {
    onPlayerInteract: ({ player }) => {
      if (player) openLoom(player).catch((e) => console.warn(`Wing Loom: ${e}`));
    },
  });
});

// Using a back piece moves it to an empty off hand (Bedrock has no swap key).
world.afterEvents.itemUse.subscribe(({ source, itemStack }) => {
  if (!PIECE_IDS.has(itemStack.typeId)) return;
  const equipment = gear(source);
  if (equipment.getEquipment(EquipmentSlot.Mainhand)?.typeId !== itemStack.typeId) return;
  if (equipment.getEquipment(EquipmentSlot.Offhand)) {
    source.sendMessage("§eEmpty your off hand first.");
    return;
  }
  equipment.setEquipment(EquipmentSlot.Offhand, equipment.getEquipment(EquipmentSlot.Mainhand));
  equipment.setEquipment(EquipmentSlot.Mainhand, undefined);
  source.playSound("armor.equip_elytra");
});

// Tell every client which flag each player's worn elytra carries.
system.runInterval(() => {
  for (const player of world.getAllPlayers()) {
    const worn = gear(player)?.getEquipment(EquipmentSlot.Chest);
    const flag = worn?.typeId === ELYTRA ? worn.getDynamicProperty(PROPERTY) ?? 0 : 0;
    if (player.getProperty(PROPERTY) !== flag) player.setProperty(PROPERTY, flag);
  }
}, 5);
