(() => {
    if (!document.body || document.readyState === 'loading') return null;

    const tags = new Set(('a article aside b blockquote br button dd div dl dt em fieldset footer '
            + 'form h1 h2 h3 h4 h5 h6 header hr img input label li main nav ol p section select '
            + 'span strong table tbody td textarea th thead tr ul video').split(' '));
    const skipped = new Set(['script', 'style', 'link', 'template', 'noscript', 'iframe', 'object', 'embed']);
    const labels = new Set(['explore', 'home', 'profile', 'reels', 'search', 'search and explore',
        'timeline: explore', 'trending', 'trends', 'use the app', 'użyj aplikacji', 'video', 'videos', 'watch']);
    const routeSegments = new Set(['accounts', 'challenge', 'checkpoint', 'explore', 'home', 'i', 'login',
        'p', 'reel', 'reels', 'search', 'status', 'video', 'videos', 'watch']);
    const safeLabel = value => {
        const label = (value || '').trim();
        if (labels.has(label.toLowerCase())) return label;
        return label.includes('Timeline: Explore') ? 'Timeline: Explore' : '';
    };
    const route = path => path.split('/').map(segment =>
        !segment || routeSegments.has(segment.toLowerCase()) ? segment : '_').join('/');

    const output = document.implementation.createHTMLDocument('Short Visit test snapshot');
    const viewport = output.createElement('meta');
    viewport.name = 'viewport';
    viewport.content = 'width=device-width, initial-scale=1';
    output.head.appendChild(viewport);
    let nodeCount = 0;
    const hiddenSelectors = window.__focusHiddenSelectors ?? [];

    function copyElement(source, target) {
        const role = source.getAttribute('role');
        if (role && /^[a-z-]{1,32}$/.test(role)) target.setAttribute('role', role);
        const testId = source.getAttribute('data-testid');
        if (testId && /^[a-zA-Z0-9_-]{1,80}$/.test(testId)) {
            target.setAttribute('data-testid', testId.replace(/[0-9]{4,}/g, '_'));
        }
        if (source.hasAttribute('data-video-id')) target.setAttribute('data-video-id', '');
        const hiddenBy = hiddenSelectors.filter(selector => source.matches(selector));
        if (hiddenBy.length) target.setAttribute('data-focus-hidden-by', hiddenBy.join(' | '));
        for (const name of ['aria-label', 'title', 'placeholder']) {
            const label = safeLabel(source.getAttribute(name));
            if (label) target.setAttribute(name, label);
        }
        if (source.localName === 'a' && source.hasAttribute('href')) {
            try {
                const url = new URL(source.getAttribute('href'), location.href);
                if (url.origin === location.origin) target.setAttribute('href', route(url.pathname));
            } catch {
                // Skip malformed links.
            }
        }
        if (source.localName === 'video' && source.hasAttribute('autoplay')) {
            target.setAttribute('autoplay', '');
        }

        const computed = getComputedStyle(source);
        target.style.display = computed.display;
        target.style.visibility = computed.visibility;
        if (computed.position === 'fixed' || computed.position === 'sticky') {
            target.style.position = computed.position;
            target.style.top = computed.top;
            target.style.bottom = computed.bottom;
        }
        if (/^(auto|scroll|overlay)$/.test(computed.overflowY)) {
            target.style.overflowY = computed.overflowY;
            target.style.height = computed.height;
            target.style.scrollSnapType = computed.scrollSnapType;
            target.style.scrollBehavior = computed.scrollBehavior;
        }
        if (computed.touchAction !== 'auto') target.style.touchAction = computed.touchAction;
        if (source.localName === 'video') {
            target.style.width = computed.width;
            target.style.height = computed.height;
        }
        if (source === document.body || source === document.documentElement) {
            target.style.backgroundColor = computed.backgroundColor;
        }
    }

    function copyChildren(source, target) {
        for (const child of source.childNodes) {
            if (++nodeCount > 20000) throw new RangeError('Snapshot node limit');
            if (child.nodeType === Node.TEXT_NODE && child.textContent.trim()) {
                target.append(safeLabel(child.textContent) || 'Content');
            } else if (child.nodeType === Node.ELEMENT_NODE && !skipped.has(child.localName)
                    && child.namespaceURI === output.documentElement.namespaceURI) {
                const element = output.createElement(tags.has(child.localName) ? child.localName : 'div');
                copyElement(child, element);
                target.appendChild(element);
                copyChildren(child, element);
            }
        }
    }

    // Measure the site's layout without the wrapper's stylesheet overrides.
    const focusSheets = ['focus-style', 'focus-scroll-lock', 'focus-status-inset']
        .map(id => document.getElementById(id)?.sheet)
        .filter(sheet => sheet && !sheet.disabled);
    try {
        for (const sheet of focusSheets) sheet.disabled = true;
        copyElement(document.documentElement, output.documentElement);
        copyElement(document.body, output.body);
        copyChildren(document.body, output.body);
        return {
            hostname: location.hostname,
            route: route(location.pathname),
            viewport: {width: innerWidth, height: innerHeight, devicePixelRatio},
            scrollY,
            filters: {
                installed: window.__focusFiltersInstalled === true && window.__focusScrollInstalled === true,
                blockVideoScroll: window.__focusVideoScrollEnabled === true,
                touchStats: window.__focusTouchStats ?? null
            },
            html: '<!doctype html>\n' + output.documentElement.outerHTML
        };
    } finally {
        for (const sheet of focusSheets) sheet.disabled = false;
    }
})()
