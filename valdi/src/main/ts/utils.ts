export function dumpObject(obj: any, indent = 0) {
    if (typeof obj !== "object") return console.log(obj);
    let prefix = ""
    for (let i = 0; i < indent; i++) {
        prefix += "    ";
    }
    for (let key of Object.keys(obj)) {
        try {
            console.log(prefix, key, typeof obj[key], obj[key]);
            if (key == "renderer") continue
            if (typeof obj[key] === "object" && indent < 10) dumpObject(obj[key], indent + 1);
        } catch (e) {}
    }
}

export function proxyProperty(module: any, functionName: string, handler: any) {
    if (!module || !module[functionName]) {
        console.warn("Function not found", functionName);
        return;
    }

    module[functionName] = new Proxy(module[functionName], {
        apply: (a, b, c) => handler(a, b, c),
        construct: (a, b, c) => handler(a, b, c)
    });
}

const pendingExportCallbacks = new WeakMap<object, Map<string, Array<() => void>>>();

export function onExportReady(moduleName: string, exportName: string, callback: (mod: any) => void) {
    const mod = require(moduleName);
    if (!mod || (typeof mod !== "object" && typeof mod !== "function")) {
        console.warn("Module not found", moduleName);
        return;
    }
    if (mod[exportName] !== undefined) {
        callback(mod);
        return;
    }

    let propMap = pendingExportCallbacks.get(mod);
    if (!propMap) {
        propMap = new Map();
        pendingExportCallbacks.set(mod, propMap);
    }

    let callbacks = propMap.get(exportName);
    if (!callbacks) {
        callbacks = [];
        propMap.set(exportName, callbacks);
        let currentVal = mod[exportName];
        Object.defineProperty(mod, exportName, {
            configurable: true,
            enumerable: true,
            get() {
                return currentVal;
            },
            set(newVal: any) {
                currentVal = newVal;
                if (newVal !== undefined) {
                    const list = propMap?.get(exportName);
                    propMap?.delete(exportName);
                    Object.defineProperty(mod, exportName, {
                        configurable: true,
                        enumerable: true,
                        writable: true,
                        value: newVal,
                    });
                    if (list) {
                        for (const cb of list) {
                            try {
                                cb();
                            } catch (e) {
                                console.error("Error in onExportReady callback", exportName, e);
                            }
                        }
                    }
                }
            },
        });
    }

    callbacks.push(() => callback(mod));
}

export function patchPrototypeMethod(
    moduleName: string,
    className: string,
    methodName: string,
    handler: (component: any, args: any[], original: (newArgs?: any[]) => any) => any
) {
    onExportReady(moduleName, className, (mod: any) => {
        const cls = mod?.[className];
        const proto = cls?.prototype;
        if (!proto || typeof proto[methodName] !== "function") {
            console.warn("Prototype method not found", className, methodName);
            return;
        }
        const origFn = proto[methodName];
        proto[methodName] = function (...args: any[]) {
            let result: any;
            try {
                result = handler(this, args, (newArgs?: any[]) => {
                    return origFn.apply(this, newArgs || args);
                });
            } catch (e) {
                console.error("Error in patched prototype method", className, methodName, e);
                return origFn.apply(this, args);
            }
            return result;
        };
    });
}

export function interceptComponent(moduleName: string, className: string, functions: any) {
    onExportReady(moduleName, className, (mod: any) => {
        proxyProperty(mod, className, (target: any, args: any[], newTarget: any) => {
            let initProxy = functions["<init>"]
            let component: any;
            if (initProxy) {
                initProxy(args, (newArgs: any[]) => {
                    component = Reflect.construct(target, newArgs || args, newTarget);
                });
            } else {
                component = Reflect.construct(target, args, newTarget);
            }
            for (let funcName of Object.keys(functions)) {
                if (funcName == "<init>" || !component[funcName]) continue
                proxyProperty(component, funcName, (target: any, thisArg: any, argumentsList: any[]) => {
                    let result: any;
                    try {
                        functions[funcName](component, argumentsList, (newArgs: any[]) => {
                            result = Reflect.apply(target, thisArg, newArgs || argumentsList);
                        });
                    } catch (e) {
                        console.error("Error in", funcName, e);
                    }
                    return result;
                });
            }
            return component;
        });
    });
}
