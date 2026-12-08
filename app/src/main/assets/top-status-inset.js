(function applyTopInset(insetPixels) {
    let style = document.getElementById('focus-status-inset');
    if (!insetPixels) {
        if (style) style.remove();
        return;
    }
    if (!document.documentElement) return;
    const inset = insetPixels / (devicePixelRatio * (window.visualViewport?.scale || 1));
    const pinned = new Set();
    const controls = 'header,nav,[role="banner"],[role="navigation"],[role="tablist"],[data-testid="ScrollSnap-List"]';
    for (const control of document.querySelectorAll(controls)) {
        let header;
        for (let node = control; node && node !== document.body; node = node.parentElement) {
            if (node.hasAttribute('data-focus-status-safe')) break;
            const computed = getComputedStyle(node);
            if (computed.position !== 'fixed' && computed.position !== 'sticky') continue;
            const top = parseFloat(computed.top);
            if (!(top >= -inset && top < inset)) continue;
            const bounds = node.getBoundingClientRect();
            if (bounds.top < inset && bounds.bottom > 0 && bounds.height <= innerHeight / 2) header = node;
        }
        if (header) pinned.add(header);
    }
    for (const header of pinned) header.setAttribute('data-focus-status-safe', '');
    if (!style) {
        style = document.createElement('style');
        style.id = 'focus-status-inset';
        (document.head || document.documentElement).appendChild(style);
    }
    let rule = '[data-focus-status-safe]{top:max(env(safe-area-inset-top,0px),'
            + inset + 'px)!important}';
    if (/(^|\.)instagram\.com$/.test(location.hostname) && location.pathname === '/') {
        // The feed nav reserves space for its fixed header.
        rule += 'section > nav:has(> div > header){display:none!important}';
    }
    if (style.textContent !== rule) style.textContent = rule;
})
