// Qaseda Wing Loom: weaves back pieces and paints flags on real elytra.
//
// The loom is a block with a real container, drawn by RP/ui/data_driven_container_screen.json to
// look like the vanilla loom. The player's materials sit in three ordinary slots. Everything else
// on screen (patterns, result, preview, hints) is a "ghost" item with no use of its own: tapping one
// quick-moves it to the player, which this script notices, undoes and treats as a button press.
import { world, system, BlockTypes, ItemStack, EquipmentSlot } from "@minecraft/server";
import { PATTERNS, SLOTS, GHOST, BLOCK } from "./config.js";

const PROPERTY = "qaseda:elytra_flag"; // on the player (read by the resource pack) and on the item
const NAMED = "qaseda:named";
const LORE = "§r§7Flag: ";
const ELYTRA = "minecraft:elytra";
const PIECE_IDS = new Set(PATTERNS.filter((p) => p.give).map((p) => p.give));

const isGhost = (item) => item !== undefined && item.typeId.startsWith(GHOST);
const bag = (player) => player.getComponent("minecraft:inventory")?.container;
const gear = (player) => player.getComponent("minecraft:equippable");

function give(player, item) {
  const left = bag(player)?.addItem(item);
  if (left) player.dimension.spawnItem(left, player.location);
}

/** Removes ghosts from a player's inventory; true if there were any. */
function purge(player) {
  const container = bag(player);
  let found = false;
  for (let i = 0; container && i < container.size; i++) {
    if (!isGhost(container.getItem(i))) continue;
    container.setItem(i, undefined);
    found = true;
  }
  return found;
}

// ---------------------------------------------------------------- recipes

const flagOf = (item) => item.getDynamicProperty(PROPERTY) ?? 0;

/** For each cost entry, the input slot that pays for it (or -1). Order in the slots is free. */
function assign(inputs, pattern) {
  const used = new Set();
  return pattern.cost.map((c) => {
    const i = inputs.findIndex((item, n) =>
      !used.has(n) && item?.typeId === c.id && item.amount >= c.n &&
      (c.id !== ELYTRA || flagOf(item) !== pattern.flag));
    if (i >= 0) used.add(i);
    return i;
  });
}

/** Editing the player's own stack keeps enchantments and wear. flag 0 is the plain look. */
function painted(item, pattern) {
  const lore = item.getLore().filter((line) => !line.startsWith(LORE));
  item.setDynamicProperty(PROPERTY, pattern.flag || undefined);
  item.setLore(pattern.flag ? [...lore, LORE + pattern.name] : lore);
  if (!item.nameTag || item.getDynamicProperty(NAMED)) { // never replace an anvil name
    item.nameTag = pattern.flag ? `§r§f${pattern.name} Elytra` : undefined;
    item.setDynamicProperty(NAMED, pattern.flag ? true : undefined);
  }
  return item;
}

function craft(loom, player) {
  const { container } = loom;
  const pattern = PATTERNS[loom.selected];
  const inputs = readInputs(container);
  const slots = assign(inputs, pattern);
  if (slots.includes(-1)) return;
  let result = pattern.give ? new ItemStack(pattern.give, 1) : undefined;
  pattern.cost.forEach((c, n) => {
    const item = inputs[slots[n]];
    if (c.id === ELYTRA) result = painted(item.clone(), pattern);
    let rest;
    if (item.amount > c.n) {
      rest = item;
      rest.amount -= c.n;
    }
    container.setItem(SLOTS.input + slots[n], rest);
  });
  give(player, result);
  player.playSound("ui.loom.take_result");
}

// ---------------------------------------------------------------- open looms

const looms = new Map(); // "dimension x y z" -> { block, container, viewers, selected, ready }
const keyOf = (block) => `${block.dimension.id} ${block.x} ${block.y} ${block.z}`;
const readInputs = (container) => [0, 1, 2].map((i) => container.getItem(SLOTS.input + i));

/** Puts the wanted ghost (or nothing) in a display slot, handing back anything a player put there. */
function show(loom, slot, id, amount = 1) {
  const item = loom.container.getItem(slot);
  if (item?.typeId === id && (!item || item.amount === amount)) return;
  if (item && !isGhost(item)) give(loom.viewers.values().next().value, item);
  loom.container.setItem(slot, id ? new ItemStack(id, amount) : undefined);
}

function draw(loom) {
  const pattern = PATTERNS[loom.selected];
  PATTERNS.forEach((p, i) => show(loom, SLOTS.pattern + i, GHOST + p.id + (i === loom.selected ? "_on" : "")));
  const inputs = readInputs(loom.container);
  const slots = assign(inputs, pattern);
  loom.ready = !slots.includes(-1);
  show(loom, SLOTS.result, loom.ready ? GHOST + pattern.id : undefined);
  show(loom, SLOTS.preview, GHOST + pattern.id);
  // hints: what is still missing, shown in the empty input slots
  const missing = pattern.cost.filter((c, n) => slots[n] < 0 && !inputs.some((item) => item?.typeId === c.id));
  for (let i = 0; i < 3; i++) {
    const hint = inputs[i] ? undefined : missing.shift();
    show(loom, SLOTS.hint + i, hint && GHOST + "need_" + hint.id.split(":")[1], hint?.n);
  }
}

function update(loom) {
  const tapped = PATTERNS.findIndex((_, i) => !loom.container.getItem(SLOTS.pattern + i));
  const taken = loom.ready && !loom.container.getItem(SLOTS.result);
  if (tapped >= 0 || taken) {
    let actor;
    for (const viewer of loom.viewers) if (purge(viewer)) actor = viewer;
    if (taken && actor) craft(loom, actor);
    if (tapped >= 0) loom.selected = tapped;
  }
  draw(loom);
}

function open(block, player) {
  const container = block.getComponent("minecraft:inventory")?.container;
  if (!container) return;
  const key = keyOf(block);
  let loom = looms.get(key);
  if (!loom) looms.set(key, loom = { block, container, viewers: new Set(), selected: 0, ready: false });
  loom.viewers.add(player);
  draw(loom);
}

/** Like the vanilla loom, closing hands the materials back. */
function close(key, player) {
  const loom = looms.get(key);
  if (!loom) return;
  if (player) loom.viewers.delete(player);
  if (player?.isValid) purge(player);
  if (loom.viewers.size) return;
  looms.delete(key);
  if (!loom.block.isValid || loom.block.typeId !== BLOCK) return;
  for (let i = 0; i < loom.container.size; i++) {
    const item = loom.container.getItem(i);
    if (!item) continue;
    if (!isGhost(item)) {
      if (!player?.isValid) continue; // nobody to return it to: keep it safe in the loom
      give(player, item);
    }
    loom.container.setItem(i, undefined);
  }
}

const filter = { blockFilter: { includeTypes: [BLOCK] } };
world.afterEvents.blockContainerOpened.subscribe(({ block, openSource }) => {
  if (openSource.entity?.typeId === "minecraft:player") open(block, openSource.entity);
}, filter);
world.afterEvents.blockContainerClosed.subscribe(({ block, closeSource }) => {
  close(keyOf(block), closeSource.entity);
}, filter);

system.runInterval(() => {
  for (const [key, loom] of looms) {
    try {
      for (const viewer of loom.viewers) if (!viewer.isValid) loom.viewers.delete(viewer);
      if (!loom.block.isValid || loom.block.typeId !== BLOCK) looms.delete(key);
      else if (!loom.viewers.size) close(key);
      else update(loom);
    } catch (e) {
      looms.delete(key);
      console.warn(`Wing Loom: ${e}`);
    }
  }
}, 1);

// Ghosts never leave the loom: not as drops when it is broken, not in anyone's inventory.
world.afterEvents.entitySpawn.subscribe(({ entity }) => {
  if (entity.isValid && entity.typeId === "minecraft:item" && isGhost(entity.getComponent("minecraft:item")?.itemStack)) entity.remove();
});
world.afterEvents.playerInventoryItemChange.subscribe(({ player, itemStack }) => {
  if (!isGhost(itemStack)) return;
  for (const loom of looms.values()) if (loom.viewers.has(player)) return; // handled as a tap
  purge(player);
});

// ---------------------------------------------------------------- wearing

// Using a back piece moves it to an empty off hand (Bedrock has no swap key).
world.afterEvents.itemUse.subscribe(({ source, itemStack }) => {
  if (!PIECE_IDS.has(itemStack.typeId)) return;
  const equipment = gear(source);
  if (!equipment || equipment.getEquipment(EquipmentSlot.Mainhand)?.typeId !== itemStack.typeId) return;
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
    const flag = worn?.typeId === ELYTRA ? flagOf(worn) : 0;
    if (player.getProperty(PROPERTY) !== flag) player.setProperty(PROPERTY, flag);
  }
}, 5);

// Block containers need an experiment; without it the loom block does not load at all.
world.afterEvents.playerSpawn.subscribe(({ player, initialSpawn }) => {
  if (initialSpawn && !BlockTypes.get(BLOCK)) {
    player.sendMessage("§eQaseda Wings: turn on the \"Upcoming Creator Features\" experiment in this world's settings to use the Wing Loom.");
  }
});
