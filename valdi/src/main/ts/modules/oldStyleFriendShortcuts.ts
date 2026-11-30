import { defineModule } from "../types";
import { patchPrototypeMethod } from "../utils";

const BUILTIN_STATIC_ORDER: Record<string, number> = {
    "unread-chat-list-id": 0,
    "unreplied-chat-list-id": 1,
    "groups-chat-list-id": 2,
    "stories-chat-list-id": 3,
    "best-friends-list-id": 4,
    "streaks-list-id": 5,
    "birthdays-list-id": 6,
    "call-log-list-id": 7,
    "new-friends-list-id": 8,
    "recently-active-friends-list-id": 9,
    "recents-list-id": 10,
    "community-chat-list-id": 11,
    "nearby-friends-list-id": 12,
    "delphi-chat-list-id": 13,
    "sent": 14,
    "public-groups-id": 15,
    "near-me": 16,
    "my_ai-list-id": 17,
};

const FALLBACK_EMOJIS: Record<string, string> = {
    "best-friends-list-id": "💛",
    "streaks-list-id": "🔥",
    "birthdays-list-id": "🎂",
    "my_ai-list-id": "🤖",
    "recents-list-id": "🕒",
    "recently-active-friends-list-id": "🟢",
    "nearby-friends-list-id": "📍",
    "new-friends-list-id": "👋",
};

const firstSeenOrder = new Map<string, number>();
let nextSeenIndex = 0;

function recordOrder(listModels: any[]) {
    for (const model of listModels) {
        const id = model?.listId;
        if (typeof id === "string" && !firstSeenOrder.has(id)) {
            firstSeenOrder.set(id, nextSeenIndex++);
        }
    }
}

function getStaticRank(model: any): [number, number] {
    const id = String(model?.listId ?? "");
    const builtinRank = BUILTIN_STATIC_ORDER[id];
    if (builtinRank !== undefined) {
        return [0, builtinRank];
    }
    if (model?.isContextual) {
        return [1, firstSeenOrder.get(id) ?? Number.MAX_SAFE_INTEGER];
    }
    return [2, firstSeenOrder.get(id) ?? Number.MAX_SAFE_INTEGER];
}

function sortStatic(listModels: any[]): any[] {
    recordOrder(listModels);
    return [...listModels].sort((a, b) => {
        const [ga, ra] = getStaticRank(a);
        const [gb, rb] = getStaticRank(b);
        if (ga !== gb) return ga - gb;
        if (ra !== rb) return ra - rb;
        return String(a?.listId ?? "").localeCompare(String(b?.listId ?? ""));
    });
}

function normalizeLegacyModel(model: any): any {
    if (!model || typeof model !== "object") return model;

    const icon = model.icon && typeof model.icon === "object" ? { ...model.icon } : {};
    const leadingIcon = model.leadingIcon && typeof model.leadingIcon === "object" ? model.leadingIcon : null;

    if (!icon.imageSrc && !icon.emoji && leadingIcon) {
        if (leadingIcon.imageSrc) icon.imageSrc = leadingIcon.imageSrc;
        if (leadingIcon.emoji) icon.emoji = leadingIcon.emoji;
    }

    if (!icon.imageSrc && !icon.emoji) {
        const fallback = FALLBACK_EMOJIS[String(model.listId ?? "")];
        if (fallback) {
            icon.emoji = fallback;
        }
    }

    const hasVisualIcon = Boolean(icon.imageSrc || icon.emoji);

    return {
        ...model,
        icon,
        // Legacy ShortcutButton hides text title when isContextual is false, rendering classic icon-only pills
        isContextual: hasVisualIcon ? false : Boolean(model.isContextual),
    };
}

export default defineModule({
    name: "Old Style Friend Shortcuts",
    enabled: config => config.oldStyleFriendShortcuts,
    init() {
        try {
            patchPrototypeMethod(
                "send_to_lists/src/SendToListPickerV2",
                "SendToListPickerV2",
                "onRender",
                (component: any, args: any[], orig: (newArgs?: any[]) => any) => {
                    if (component?.viewModel?.enableV2UI === true && typeof component.onRenderLegacyUI === "function") {
                        if (component.state) {
                            component.state.showLabelInV1 = false;
                            component.state.pinCreateShortcutToLeft = false;
                        }
                        return component.onRenderLegacyUI();
                    }
                    return orig(args);
                }
            );

            patchPrototypeMethod(
                "send_to_lists/src/SendToListPickerV2",
                "SendToListPickerV2",
                "renderLegacyUIList",
                (component: any, args: any[], orig: (newArgs?: any[]) => any) => {
                    if (component?.viewModel?.enableV2UI === true && Array.isArray(args?.[0])) {
                        const normalized = sortStatic(args[0]).map(normalizeLegacyModel);
                        return orig([normalized, ...args.slice(1)]);
                    }
                    return orig(args);
                }
            );
        } catch (e) {
            console.error("Failed to initialize Old Style Friend Shortcuts", e);
        }
    },
});
