(function(q) {
    "use strict";
    const limitTime = performance.now() + 700;
    let work = 0;
    const BUDGET = {};
    const roles = new Set("button link checkbox radio switch tab menuitem menuitemcheckbox menuitemradio option textbox searchbox combobox listbox slider spinbutton heading img group region row cell gridcell columnheader rowheader table list listitem article dialog form toolbar navigation".split(" "));
    const contents = new Set("button link tab option menuitem menuitemcheckbox menuitemradio heading row cell gridcell columnheader rowheader listitem".split(" "));
    const visibility = new WeakMap();
    function check() {
        if (++work > 52000 || (work % 16 === 0 && performance.now() > limitTime)) throw BUDGET;
    }
    function norm(value) {
        return String(value || "").replace(/\s+/gu, " ").trim().normalize("NFC");
    }
    const attr = (node, key) => node.getAttribute(key) || "";
    const tag = node => node.localName.toLowerCase();
    function role(node) {
        const explicit = norm(attr(node, "role")).toLowerCase().split(" ");
        for (const candidate of explicit) {
            if (candidate === "none" || candidate === "presentation") return "";
            if (roles.has(candidate)) return candidate;
        }
        const t = tag(node);
        if (t === "button" || t === "summary") return "button";
        if ((t === "a" || t === "area") && node.hasAttribute("href")) return "link";
        if (t === "input") {
            if (node.type === "hidden" || node.type === "password") return "";
            if (["button","submit","reset","image"].includes(node.type)) return "button";
            if (node.type === "checkbox" || node.type === "radio") return node.type;
            if (node.type === "search") return "searchbox";
            if (node.type === "number") return "spinbutton";
            if (node.type === "range") return "slider";
            if (["text","email","url","tel"].includes(node.type)) return "textbox";
        }
        if (t === "textarea" || node.isContentEditable && node.hasAttribute("contenteditable")) return "textbox";
        if (t === "select") return node.multiple || node.size > 1 ? "listbox" : "combobox";
        if (t === "option") return "option";
        if (t === "tr") return "row";
        if (t === "td") return "cell";
        if (t === "th") return attr(node,"scope").startsWith("row") ? "rowheader" : "columnheader";
        if (t === "table") return "table";
        if (t === "li") return "listitem";
        if (t === "ul" || t === "ol" || t === "menu") return "list";
        if (/^h[1-6]$/.test(t)) return "heading";
        if (t === "img" && (attr(node,"alt") || attr(node,"title"))) return "img";
        if (t === "fieldset") return "group";
        if (t === "nav") return "navigation";
        if (t === "article" || t === "dialog" || t === "form") return t;
        if (t === "section" && (attr(node,"aria-label") || attr(node,"aria-labelledby"))) return "region";
        return "";
    }
    function concealed(node) {
        let current = node;
        let hidden = false;
        while (current) {
            check();
            // The closed-details decision depends on the original node; do not cache it.
            if (tag(current) === "details" && !current.open && current !== node) {
                let summary = current.firstElementChild;
                for (; summary && tag(summary) !== "summary"; summary=summary.nextElementSibling) check();
                if (!summary || !summary.contains(node)) return true;
            }
            let self = visibility.get(current);
            if (self === undefined) {
                const style = getComputedStyle(current);
                self = current.hidden || current.inert || attr(current,"aria-hidden").toLowerCase() === "true"
                    || style.display === "none" || style.visibility === "hidden" || style.visibility === "collapse"
                    || style.contentVisibility === "hidden" || Number(style.opacity) === 0;
                visibility.set(current,Boolean(self));
            }
            if (self) { hidden = true; break; }
            current = current.parentElement;
        }
        return hidden;
    }
    function walk(root, includeRoot, fn) {
        if (includeRoot && fn(root) === false) return;
        const iterator = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT);
        for (let n = iterator.nextNode(); n; n = iterator.nextNode()) {
            check();
            if (fn(n) === false) return;
        }
    }
    function text(node, hiddenReferences, alternative) {
        const fragments = [];
        let length = 0;
        function add(value, spaceBefore) {
            if (!value) return;
            check();
            length += value.length;
            if (length > 4096) throw BUDGET;
            if (spaceBefore) fragments.push(" ");
            fragments.push(value);
        }
        function one(n, depth) {
            check();
            if (depth > 48) throw BUDGET;
            if (n.nodeType === Node.TEXT_NODE) { add(n.nodeValue, false); return; }
            if (n.nodeType !== Node.ELEMENT_NODE) return;
            const t = tag(n);
            if (["script","style","template","noscript"].includes(t)) return;
            if (!hiddenReferences && concealed(n)) return;
            if (alternative) {
                const alternativeText = n !== node && norm(attr(n,"aria-label")) || (t === "img" && norm(attr(n,"alt")));
                if (alternativeText) { add(alternativeText,true); return; }
                if (t === "svg") {
                    const title = Array.from(n.children).find(child => tag(child) === "title");
                    if (title) one(title, depth + 1);
                    return;
                }
            } else if (t === "svg" || t === "title") return;
            const block = t === "br" || !["none","inline","contents"].includes(getComputedStyle(n).display);
            if (block) add(" ", false);
            for (let child = n.firstChild; child; child = child.nextSibling) one(child,depth + 1);
            if (block) add(" ", false);
        }
        one(node,0);
        return norm(fragments.join(""));
    }
    function uniqueId(id) {
        if (!id || id.length > 240) return null;
        const found = document.querySelectorAll("#" + CSS.escape(id));
        return found.length === 1 ? found[0] : null;
    }
    function name(node, roleName) {
        const references = norm(attr(node,"aria-labelledby"));
        if (references) {
            let names = [];
            for (const id of references.split(" ")) {
                check();
                const ref = uniqueId(id);
                if (!ref) return ""; // Ignore no ambiguous accessible-name references.
                const value = norm(attr(ref,"aria-label")) || text(ref,true,true);
                if (value) names.push(value);
            }
            if (names.length) return norm(names.join(" "));
        }
        const explicit = norm(attr(node,"aria-label"));
        if (explicit) return explicit;
        if (node.labels && node.labels.length) {
            const labels = [];
            for (const label of node.labels) { check(); if (!concealed(label)) labels.push(text(label,false,true)); }
            const joined = norm(labels.join(" "));
            if (joined) return joined;
        }
        const type = node.type;
        if (tag(node) === "input" && ["button","submit","reset","image"].includes(type)) {
            const supplied = norm(attr(node,type === "image" ? "alt" : "value"));
            if (supplied) return supplied;
        }
        if (tag(node) === "img") {
            const alt = norm(attr(node,"alt"));
            if (alt) return alt;
        }
        if (contents.has(roleName)) {
            const fromContent = text(node,false,true);
            if (fromContent) return fromContent;
        }
        return norm(attr(node,"title"));
    }
    function icon(node) {
        let match = false;
        walk(node,false,function(candidate) {
            const t = tag(candidate);
            if (candidate.namespaceURI !== "http://www.w3.org/2000/svg") return;
            const svg = candidate.closest("svg");
            if (!svg || !Array.from(svg.getClientRects()).some(r=>r.width>0 && r.height>0)) return;
            // Glyphs are often intentionally ARIA-hidden; reject CSS-hidden markers instead.
            for (let glyph=candidate; glyph && glyph!==node; glyph=glyph.parentElement) {
                check();
                const style=getComputedStyle(glyph);
                if (glyph.hidden || style.display==="none" || style.visibility!=="visible" || Number(style.opacity)===0) return;
                if (glyph.namespaceURI!=="http://www.w3.org/2000/svg" && role(glyph)) return;
            }
            if (q.icon_href && t === "use" &&
                (attr(candidate,"href") === q.icon_href || attr(candidate,"xlink:href") === q.icon_href)) {
                match = true; return false;
            }
            if (t === "svg" && (q.icon_testid && attr(candidate,"data-testid") === q.icon_testid
                || q.icon_data_icon && attr(candidate,"data-icon") === q.icon_data_icon)) {
                match = true; return false;
            }
        });
        return match;
    }
    function selector(node) {
        let path = [];
        for (let n = node; n; n = n.parentElement) {
            check();
            if (n.id && uniqueId(n.id) === n) { path.unshift("#" + CSS.escape(n.id)); break; }
            let index = 1;
            for (let previous = n.previousElementSibling; previous; previous = previous.previousElementSibling) {
                check(); if (previous.localName === n.localName) ++index;
            }
            path.unshift(CSS.escape(n.localName) + ":nth-of-type(" + index + ")");
            if (path.length > 24) return "";
        }
        const result = path.join(">");
        if (result.length > 340) return "";
        const matches = document.querySelectorAll(result);
        return matches.length === 1 && matches[0] === node ? result : "";
    }
    function result(state, reason) {
        return { semantic_state:state, reason:reason, coverage:"top_document", document_url:location.href,
            verified:state === "resolved", read_only:true, revalidate_before_action:true };
    }
    function finish(state, reason) { return { proof:result(state,reason), target:null }; }
    try {
        if (q.scope_selector) document.documentElement.matches(q.scope_selector);
        const wantedName = norm(q.name);
        const scopeName = norm(q.scope_name), scopeText = norm(q.scope_text);
        const scopeRequest = q.scope_role || scopeName || scopeText || q.scope_selector;
        let scope = document.documentElement;
        if (scopeRequest) {
            let scopes = [];
            walk(document.documentElement,true,function(candidate) {
                if (q.scope_selector && !candidate.matches(q.scope_selector)) return;
                const actualRole = role(candidate);
                if (q.scope_role && actualRole !== q.scope_role || concealed(candidate)) return;
                if (scopeName && name(candidate,actualRole) !== scopeName) return;
                if (scopeText && text(candidate,false,false) !== scopeText) return;
                scopes.push(candidate);
                if (scopes.length === 2) return false;
            });
            if (scopes.length === 0) return finish("no_match","scope_not_found");
            if (scopes.length > 1) return finish("ambiguous","multiple_scopes");
            scope = scopes[0];
        }
        let targets = [];
        walk(scope,!scopeRequest,function(candidate) {
            if (role(candidate) !== q.role || concealed(candidate)
                || (tag(candidate) === "input" && ["password","hidden"].includes(candidate.type))) return;
            if (wantedName ? name(candidate,q.role) !== wantedName : !icon(candidate)) return;
            const rects = Array.from(candidate.getClientRects()).filter(rect=>rect.width>0 && rect.height>0);
            if (!rects.length) return;
            targets.push({ candidate:candidate, rects:rects });
            if (targets.length >= 2) return false;
        });
        if (targets.length === 0) return finish("no_match","target_not_found");
        if (targets.length > 1) return finish("ambiguous","multiple_targets");
        const selected = targets[0], candidate = selected.candidate;
        const css = selector(candidate);
        if (!css) return finish("inconclusive","selector_not_verified");
        const proof = result("resolved","unique_semantic_target");
        proof.selector = css;
        proof.role = q.role;
        proof.name = wantedName;
        proof.matched_by = wantedName ? "role_and_exact_name" : "role_and_grounded_svg";
        proof.offscreen = !selected.rects.some(r=>r.bottom > 0 && r.right > 0 && r.left < innerWidth && r.top < innerHeight);
        proof.enabled = !candidate.matches(":disabled") && !candidate.closest('[aria-disabled="true"]');
        return { proof:proof,target:candidate };
    } catch (problem) {
        return finish("inconclusive",problem === BUDGET ? "scan_budget_exceeded" : "semantic_probe_failed");
    }
})
