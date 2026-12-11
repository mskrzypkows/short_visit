(() => {
    const state = window.__focusBottomComposer || (window.__focusBottomComposer = {});

    // Small scrollers are auto-growing composer internals, not the page content.
    function isContentScroller(element, bounds) {
        const overflow = getComputedStyle(element).overflowY;
        return (overflow === 'auto' || overflow === 'scroll') && bounds.height > innerHeight / 2
                && element.scrollHeight > element.clientHeight + 1;
    }

    // A text field in a bar that stays at the viewport bottom: fixed or sticky, or the last row of a
    // full-height app shell that the document cannot scroll away.
    function findPinnedBar(field) {
        const fieldBounds = field.getBoundingClientRect();
        if (!fieldBounds.width || !fieldBounds.height || getComputedStyle(field).visibility === 'hidden') {
            return null;
        }
        const scrolling = document.scrollingElement;
        const documentScrolls = !!scrolling && scrolling.scrollHeight > innerHeight + 1;
        let inScrollContainer = false;
        for (let node = field.parentElement; node && node !== document.body; node = node.parentElement) {
            const position = getComputedStyle(node).position;
            const pinnable = position === 'fixed' || position === 'sticky' || !documentScrolls && !inScrollContainer;
            const bounds = node.getBoundingClientRect();
            if (pinnable && Math.abs(bounds.bottom - innerHeight) < 2 && bounds.height <= innerHeight / 2) return node;
            if (isContentScroller(node, bounds)) inScrollContainer = true;
        }
        return null;
    }

    function check() {
        state.scheduled = false;
        const fields = 'textarea,input:not([type]),input[type="text"],[contenteditable="true"],[role="textbox"]';
        // Keep a found bar pinned while it exists: sites slide it during scrolling, and releasing the
        // padding then resizes the page and makes the bar blink.
        if (!state.bar?.isConnected || !state.bar.querySelector(fields)) {
            state.bar = null;
            for (const field of document.querySelectorAll(fields)) {
                state.bar = findPinnedBar(field);
                if (state.bar) break;
            }
        }
        const pinned = !!state.bar;
        if (state.pinned === pinned) return;
        state.pinned = pinned;
        window.FocusBridge?.onBottomComposerChanged(pinned);
    }

    function schedule() {
        if (state.scheduled) return;
        state.scheduled = true;
        setTimeout(check, 150);
    }

    if (!state.installed && document.documentElement) {
        state.installed = true;
        // Comment composers mount after the page loads.
        new MutationObserver(schedule).observe(document.documentElement, {childList: true, subtree: true});
        addEventListener('resize', schedule);
    }
    delete state.pinned;
    check();
})()
