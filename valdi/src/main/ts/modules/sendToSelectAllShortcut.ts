import { defineModule } from "../types";
import { interceptComponent, patchPrototypeMethod } from "../utils";

const SELECT_ALL_LIST_ID = "__hollowify_select_all__";
const SYSTEM_BLACKLIST_USER_IDS = new Set([
    "b42f1f70-5a8b-4c53-8c25-34e7ec9e6781", // My AI
    "84ee8839-3911-492d-8b94-72dd80f3713a", // Team Snapchat
]);

let activeSendToComponent: any = null;
let activeSendToPicker: any = null;

function getEnums(): {
    EntityType: any;
    EventType: any;
    SelectAllMode: any;
    SectionId: any;
} | null {
    try {
        const { EntityType } = require("send_to/src/entities/entities");
        const { EventType, SelectAllMode } = require("send_to/src/sections/events");
        const { SectionId } = require("send_to/src/sections/sections");
        return { EntityType, EventType, SelectAllMode, SectionId };
    } catch (e) {
        console.error("Failed to resolve SendTo enums", e);
        return null;
    }
}

function getAllowedSectionIds(SectionId: any): Set<any> {
    return new Set(
        [
            SectionId.BEST_FRIENDS,
            SectionId.RECENTS,
            SectionId.REPLY,
            SectionId.LAST_SNAP,
            SectionId.GROUPS,
            SectionId.TOP_GROUPS,
            SectionId.SNAPPABLE,
            SectionId.CONTACTS,
        ].filter(v => v !== undefined && v !== null)
    );
}

function getSectionKey(section: any): any {
    if (!section || typeof section !== "object") return undefined;
    return section.key !== undefined ? section.key : section.sectionId;
}

function collectSectionEntities(
    section: any,
    fromSection: any,
    EntityType: any,
    seenKeys: Set<string>,
    out: Array<{ entity: any; fromSection: any }>
) {
    if (!section || typeof section !== "object") return;

    if (Array.isArray(section.entities)) {
        for (const entity of section.entities) {
            if (!entity || entity.selectable === false) continue;

            const cid = entity.compositeId;
            const entityType = entity.type !== undefined ? entity.type : cid?.type;
            if (entityType !== EntityType.USER && entityType !== EntityType.GROUP) continue;
            if (!cid || cid.id === undefined || cid.id === null) continue;

            const idStr = String(cid.id);
            if (SYSTEM_BLACKLIST_USER_IDS.has(idStr)) continue;

            const key = `${String(cid.type)}:${idStr}`;
            if (seenKeys.has(key)) continue;
            seenKeys.add(key);

            out.push({ entity, fromSection });
        }
    }

    if (Array.isArray(section.subSections)) {
        for (const sub of section.subSections) {
            const subKey = getSectionKey(sub);
            collectSectionEntities(sub, subKey !== undefined ? subKey : fromSection, EntityType, seenKeys, out);
        }
    }
}

function getSelectedKeys(selections: any): Set<string> {
    const selected = new Set<string>();
    if (!selections) return selected;

    try {
        const arr = typeof selections.toArray === "function" ? selections.toArray() : null;
        if (Array.isArray(arr)) {
            for (const entry of arr) {
                const cid = entry?.entity?.compositeId ?? entry?.compositeId;
                if (cid && cid.id !== undefined && cid.id !== null) {
                    selected.add(`${String(cid.type)}:${String(cid.id)}`);
                }
            }
        }
    } catch (e) {
        console.error("Failed reading EntitySelectionState", e);
    }
    return selected;
}

function getSelectAllState(): {
    items: Array<{ entity: any; fromSection: any }>;
    firstSectionId: any;
    count: number;
    allSelected: boolean;
} {
    const enums = getEnums();
    const vm = activeSendToComponent?.viewModel;
    if (!enums || !vm || !Array.isArray(vm.sectionDataModels)) {
        return { items: [], firstSectionId: null, count: 0, allSelected: false };
    }

    const { EntityType, SectionId } = enums;
    const allowedSections = getAllowedSectionIds(SectionId);
    const seenKeys = new Set<string>();
    const items: Array<{ entity: any; fromSection: any }> = [];
    let firstSectionId: any = null;

    for (const section of vm.sectionDataModels) {
        const secId = getSectionKey(section);
        if (secId === undefined || !allowedSections.has(secId)) continue;
        if (firstSectionId === null) firstSectionId = secId;
        collectSectionEntities(section, secId, EntityType, seenKeys, items);
    }

    if (items.length === 0) {
        return { items: [], firstSectionId, count: 0, allSelected: false };
    }

    const selectedKeys = getSelectedKeys(vm.selections);
    let selectedCount = 0;
    for (const item of items) {
        const cid = item.entity.compositeId;
        if (selectedKeys.has(`${String(cid.type)}:${String(cid.id)}`)) {
            selectedCount++;
        }
    }

    return {
        items,
        firstSectionId: firstSectionId ?? SectionId.BEST_FRIENDS,
        count: items.length,
        allSelected: selectedCount > 0 && selectedCount === items.length,
    };
}

function buildPillTitle(count: number, allSelected: boolean): string {
    if (allSelected) return "Deselect All";
    if (count > 0) return `Select All (${count})`;
    return "Select All";
}

function buildSelectAllItemModel(title: string) {
    return {
        listId: SELECT_ALL_LIST_ID,
        name: title,
        isContextual: true,
        icon: { emoji: "⚡" },
        leadingIcon: { emoji: "⚡" },
        description: "Select all friends and groups",
    };
}

function isSelectAllAccessibilityId(id: any): boolean {
    return typeof id === "string" && (
        id.startsWith("list-picker-pill-Select All") ||
        id === "list-picker-pill-Deselect All"
    );
}

function hasActiveValdiSendToHost(): boolean {
    return Boolean(activeSendToComponent && typeof activeSendToComponent?.context?.onEvent === "function");
}

function triggerSelectAll(pickerComponent: any): boolean {
    const enums = getEnums();
    const onEvent = activeSendToComponent?.context?.onEvent;
    if (!enums || typeof onEvent !== "function") return false;

    const { EventType, SelectAllMode } = enums;
    const { items, firstSectionId, allSelected } = getSelectAllState();
    if (items.length === 0) return false;

    onEvent({
        type: EventType.SELECT_ALL_ENTITIES,
        entitySelections: items,
        mode: allSelected ? SelectAllMode.DESELECT : SelectAllMode.SELECT,
        sectionId: firstSectionId,
    });

    try {
        pickerComponent?.setState?.({});
    } catch {}
    return true;
}

function ensurePickerHasSelectAllModel(picker: any) {
    if (!picker || !picker.viewModel || picker.viewModel.enableV2UI === true) return;
    if (!hasActiveValdiSendToHost()) return;

    const { count, allSelected } = getSelectAllState();
    const title = buildPillTitle(count, allSelected);
    const listModels = picker.viewModel.listModels;
    if (!Array.isArray(listModels)) return;

    const existing = listModels.find((item: any) => item?.listId === SELECT_ALL_LIST_ID);
    if (existing) {
        existing.name = title;
        if (picker.listIdToListPickerItemModelMap) {
            picker.listIdToListPickerItemModelMap[SELECT_ALL_LIST_ID] = existing;
        }
    } else {
        const model = buildSelectAllItemModel(title);
        picker.viewModel.listModels = [model, ...listModels];
        if (picker.listIdToListPickerItemModelMap) {
            picker.listIdToListPickerItemModelMap[SELECT_ALL_LIST_ID] = model;
        }
    }
}

function trackSendToHost(modulePath: string, className: string) {
    try {
        patchPrototypeMethod(modulePath, className, "onViewModelUpdate", (component, args, orig) => {
            activeSendToComponent = component;
            const res = orig(args);
            try {
                if (activeSendToPicker) {
                    ensurePickerHasSelectAllModel(activeSendToPicker);
                    activeSendToPicker.setState?.({});
                }
            } catch {}
            return res;
        });

        patchPrototypeMethod(modulePath, className, "onRender", (component, args, orig) => {
            activeSendToComponent = component;
            return orig(args);
        });

        patchPrototypeMethod(modulePath, className, "onDestroy", (component, args, orig) => {
            if (activeSendToComponent === component) {
                activeSendToComponent = null;
            }
            return orig(args);
        });
    } catch (e) {
        console.debug(`SendTo host patch skipped for ${className}`, e);
    }
}

export default defineModule({
    name: "Send To Select All Shortcut",
    enabled: config => config.sendToSelectAllShortcut,
    init() {
        trackSendToHost("send_to/src/SendToComponent", "SendToComponent");
        trackSendToHost("send_to/src/send_to_tray/SendToTrayComponent", "SendToTrayComponent");

        try {
            patchPrototypeMethod(
                "send_to/src/sections/shortcuts/ShortcutsCarouselSection",
                "ShortcutsCarouselSection",
                "onRender",
                (component: any, args: any[], orig: (newArgs?: any[]) => any) => {
                    const vm = component?.viewModel;
                    const enums = getEnums();
                    if (vm && enums && Array.isArray(vm.entities) && hasActiveValdiSendToHost()) {
                        const { count, allSelected } = getSelectAllState();
                        const title = buildPillTitle(count, allSelected);
                        const selectAllEntity = {
                            type: enums.EntityType.SHORTCUT,
                            listId: SELECT_ALL_LIST_ID,
                            compositeId: {
                                type: enums.EntityType.SHORTCUT,
                                id: SELECT_ALL_LIST_ID,
                            },
                            title,
                            itemModel: buildSelectAllItemModel(title),
                        };
                        const filtered = vm.entities.filter(
                            (e: any) => e?.listId !== SELECT_ALL_LIST_ID && e?.itemModel?.listId !== SELECT_ALL_LIST_ID
                        );
                        vm.entities = [selectAllEntity, ...filtered];
                    }
                    return orig(args);
                }
            );
        } catch (e) {
            console.error("Failed to patch ShortcutsCarouselSection", e);
        }

        try {
            patchPrototypeMethod(
                "send_to_lists/src/SendToListPickerV2",
                "SendToListPickerV2",
                "onViewModelUpdate",
                (component: any, args: any[], orig: (newArgs?: any[]) => any) => {
                    if (!component?.viewModel?.enableV2UI && hasActiveValdiSendToHost()) {
                        activeSendToPicker = component;
                        ensurePickerHasSelectAllModel(component);
                    }
                    return orig(args);
                }
            );

            patchPrototypeMethod(
                "send_to_lists/src/SendToListPickerV2",
                "SendToListPickerV2",
                "onRender",
                (component: any, args: any[], orig: (newArgs?: any[]) => any) => {
                    if (!component?.viewModel?.enableV2UI && hasActiveValdiSendToHost()) {
                        activeSendToPicker = component;
                        ensurePickerHasSelectAllModel(component);
                    }
                    return orig(args);
                }
            );

            patchPrototypeMethod(
                "send_to_lists/src/SendToListPickerV2",
                "SendToListPickerV2",
                "onScrollAndTap",
                (component: any, args: any[], orig: (newArgs?: any[]) => any) => {
                    if (!component?.viewModel?.enableV2UI && args?.[0] === SELECT_ALL_LIST_ID && hasActiveValdiSendToHost()) {
                        if (triggerSelectAll(component)) {
                            return;
                        }
                    }
                    return orig(args);
                }
            );

            // Instance arrow callbacks on SendToListPickerV2
            interceptComponent(
                "send_to_lists/src/SendToListPickerV2",
                "SendToListPickerV2",
                {
                    onButtonSelected: (component: any, args: any[], orig: (newArgs?: any[]) => void) => {
                        if (!component?.viewModel?.enableV2UI && args?.[0] === SELECT_ALL_LIST_ID && hasActiveValdiSendToHost()) {
                            if (triggerSelectAll(component)) {
                                return;
                            }
                        }
                        orig(args);
                    },
                    onButtonLongPressed: (component: any, args: any[], orig: (newArgs?: any[]) => void) => {
                        if (!component?.viewModel?.enableV2UI && args?.[0] === SELECT_ALL_LIST_ID && hasActiveValdiSendToHost()) {
                            return;
                        }
                        orig(args);
                    },
                    onButtonDoubleTapSelected: (component: any, args: any[], orig: (newArgs?: any[]) => void) => {
                        if (!component?.viewModel?.enableV2UI && args?.[0] === SELECT_ALL_LIST_ID && hasActiveValdiSendToHost()) {
                            if (triggerSelectAll(component)) {
                                return;
                            }
                        }
                        orig(args);
                    },
                }
            );
        } catch (e) {
            console.error("Failed to intercept SendToListPickerV2 for Select All", e);
        }

        try {
            patchPrototypeMethod(
                "shortcutui/src/ShortcutButtonV2",
                "ShortcutButtonV2",
                "onRender",
                (component: any, args: any[], orig: (newArgs?: any[]) => any) => {
                    if (component?.viewModel?.listId === SELECT_ALL_LIST_ID && hasActiveValdiSendToHost()) {
                        component.viewModel.isSelected = getSelectAllState().allSelected;
                    }
                    return orig(args);
                }
            );
        } catch (e) {
            console.debug("ShortcutButtonV2 patch skipped", e);
        }

        try {
            patchPrototypeMethod(
                "shortcutui/src/ShortcutButton",
                "ShortcutButton",
                "onRender",
                (component: any, args: any[], orig: (newArgs?: any[]) => any) => {
                    if (isSelectAllAccessibilityId(component?.viewModel?.accessibilityId) && hasActiveValdiSendToHost()) {
                        component.viewModel.selected = getSelectAllState().allSelected;
                    }
                    return orig(args);
                }
            );
        } catch (e) {
            console.debug("ShortcutButton patch skipped", e);
        }
    },
});
