"""The Wing Loom screen: a copy of the vanilla loom layout for a data-driven block container.

Only the screen of blocks with exactly SIZE slots changes; other custom containers keep the default look.
"""
PATTERNS = 18                                      # 7 columns, like the vanilla pattern book
SLOTS = {"pattern": 0, "input": PATTERNS, "result": PATTERNS + 3, "preview": PATTERNS + 4, "hint": PATTERNS + 5}
SIZE = PATTERNS + 8
NS = "data_driven_container"
TOP_LEFT = {"anchor_from": "top_left", "anchor_to": "top_left"}


def tap(pocket_ids=("menu_select", "menu_ok", "menu_secondary_select", "controller_select", "menu_auto_place",
                    "controller_secondary_select", "menu_inventory_drop", "menu_inventory_drop_all")):
    """Whatever the input device, one press quick-moves the ghost, which the script reads as a click."""
    maps = [{"from_button_id": f"button.{b}", "to_button_id": "button.container_auto_place", "mapping_type": "pressed"} for b in pocket_ids]
    maps.append({"from_button_id": "button.controller_back", "to_button_id": "button.container_auto_place", "mapping_type": "pressed", "ignored": "(not $is_ps4)"})
    return maps + [{"to_button_id": "button.container_slot_hovered", "mapping_type": "pressed"}]


def slot(kind, index, x, y, **more):
    return {f"{kind}_{index}@{NS}.qaseda_{kind}": {"collection_index": index, "offset": [x, y], **more}}


def screen():
    plain = {"$button_ref": "common.empty_panel", "$background_images": "common.empty_panel", "focus_enabled": False}
    item = {"$item_collection_name": "container_items", **TOP_LEFT}
    y = 12
    inputs = []
    for i in range(3):
        x = 20 * i
        inputs += [{f"cell_{i}@common.cell_image": {"size": [18, 18], "offset": [x, y], "layer": 1, **TOP_LEFT}},
                   slot("hint", SLOTS["hint"] + i, x, y, layer=2),
                   {f"veil_{i}": {"type": "image", "texture": "textures/ui/White", "color": [.545, .545, .545], "alpha": .55, "size": [16, 16], "offset": [x + 1, y + 1], "layer": 35, **TOP_LEFT}},
                   slot("input", SLOTS["input"] + i, x, y, layer=40)]
    ours = f"($container_size = {SIZE})"
    look = {"$screen_bg_content": "common.screen_background", "$screen_background_alpha": .4}
    return {
        "namespace": NS,
        "qaseda_tap_button@common.container_slot_button_prototype": {"button_mappings": tap(), "sound_name": "ui.loom.select_pattern", "sound_volume": 1.0, "sound_pitch": 1.0},
        "qaseda_pattern@common.container_item": {"$item_collection_name": "container_items", "$button_ref": f"{NS}.qaseda_tap_button", "$stack_count_required": False},
        "qaseda_result@common.container_item": {**item, "$button_ref": f"{NS}.qaseda_tap_button", "$stack_count_required": False},
        "qaseda_input@common.container_item": {**item, "$background_images": "common.empty_panel"},
        "qaseda_hint@common.container_item": {**item, **plain},
        "qaseda_preview@common.container_item": {**item, **plain, "size": [26, 26], "$cell_image_size": [26, 26], "$item_renderer_panel_size": [26, 26],
                                                 "$item_renderer_size": [24, 24], "$stack_count_required": False},
        "qaseda_pattern_grid": {"type": "grid", "grid_rescaling_type": "horizontal", **TOP_LEFT, "offset": [6, 6], "layer": 3, "size": [126, "default"],
                                "maximum_grid_items": PATTERNS, "collection_name": "container_items", "$item_collection_name": "container_items",
                                "grid_item_template": f"{NS}.qaseda_pattern"},
        "qaseda_book@common.root_panel": {"size": [146, 166], "controls": [
            {"bg@common.common_panel": {"$show_close_button": False}},
            {"book_bg@common.container_scroll_background_image": {"size": ["100% - 10px", "100% - 10px"], "layer": 2}},
            {f"patterns@{NS}.qaseda_pattern_grid": {}}]},
        "qaseda_work_area": {"type": "collection_panel", "collection_name": "container_items", "size": [140, 42], "anchor_from": "top_middle", "anchor_to": "top_middle",
                             "offset": [0, 23], "layer": 3, "controls": [
            *inputs,
            {"arrow@loom.arrow_icon": {"offset": [64, y + 3], "layer": 2, **TOP_LEFT}},
            slot("result", SLOTS["result"], 88, y, layer=2),
            {"frame@loom.banner_outline": {"size": [28, 42], "offset": [112, 0], "layer": 1, **TOP_LEFT}},
            slot("preview", SLOTS["preview"], 113, 8, layer=2)]},
        "qaseda_right@common.root_panel": {"layer": 1, "controls": [
            {"common_panel@common.common_panel": {"$show_close_button": False}},
            {"content": {"type": "panel", "layer": 2, "controls": [
                {"title": {"type": "label", "anchor_from": "top_middle", "anchor_to": "top_middle", "offset": [0, 5], "layer": 1, "color": "$title_text_color",
                           "text": "$container_title", "localize": True}},
                {f"work_area@{NS}.qaseda_work_area": {}},
                {"inventory_panel_bottom_half_with_label@common.inventory_panel_bottom_half_with_label": {}},
                {"hotbar_grid@common.hotbar_grid_template": {}}]}}]},
        "qaseda_close@common.root_panel": {"size": [30, 20], "anchor_from": "top_right", "anchor_to": "bottom_right", "controls": [
            {"background@loom.toolbar_background": {"size": ["100%", "100% + 8px"], "offset": [0, -3], "anchor_from": "top_right", "anchor_to": "top_right"}},
            {"close@common.light_close_button": {"offset": [0, 0], "anchor_from": "center", "anchor_to": "center", "layer": 5}}]},
        "qaseda_close_anchor": {"type": "panel", "size": [0, 0], "inherit_max_sibling_height": True, "controls": [{f"close@{NS}.qaseda_close": {}}]},
        "qaseda_loom_panel": {"type": "panel", "controls": [
            {"loom": {"type": "stack_panel", "orientation": "horizontal", "size": ["100%c", "100%cm"], "controls": [
                {f"book@{NS}.qaseda_book": {}}, {"fold@loom.center_fold": {}}, {f"right@{NS}.qaseda_right": {}}, {f"close_anchor@{NS}.qaseda_close_anchor": {}}]}},
            {"container_gamepad_helpers@common.container_gamepad_helpers": {}},
            {"selected_item_details_factory@common.selected_item_details_factory": {}},
            {"item_lock_notification_factory@common.item_lock_notification_factory": {}},
            {"inventory_selected_icon_button@common.inventory_selected_icon_button": {}},
            {"inventory_take_progress_icon_button@common.inventory_take_progress_icon_button": {}},
            {"flying_item_renderer@common.flying_item_renderer": {"layer": 90}},
            {"gamepad_cursor@common.gamepad_cursor_button": {}}]},
        # overrides the vanilla control of the same name; the last two entries are the vanilla ones
        "screen": {"variables": [
            {"requires": ours, "$screen_content": f"{NS}.qaseda_loom_panel", **look},
            {"requires": f"($desktop_screen and not {ours})", "$screen_content": f"{NS}.desktop_panel", **look},
            {"requires": f"($pocket_screen and not {ours})", "$use_custom_pocket_toast": True, "$screen_content": f"{NS}.pocket_panel"}]},
    }
