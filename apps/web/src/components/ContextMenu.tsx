import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react';
import { createPortal } from 'react-dom';

export interface MenuItem { key: string; label: string; icon?: ReactNode; danger?: boolean; onSelect: () => void; /** a line above this one */ divider?: boolean }

const folds = () => document.documentElement.dataset.ui === 'liquid' && !matchMedia('(prefers-reduced-motion: reduce)').matches;

/**
 * The menu of an item: opened by a right click, a long press or the "more" button. The same markup as TurboMusic's menus (its components/Menu.tsx), which is what
 * the engine's looks style: a `bt-menu` that is not a `bt-popover`, whose rows and lines lie side by side in one `data-glass-list`. A box around each row would
 * hide the rows from Expressive's tiles and staggered entrance. Drawn on the page itself (a portal, above the dock), clamped to the window, grown from the point
 * that was pressed, and closed by Escape, a click elsewhere or a scroll. Liquid Glass folds it back into that point (`data-leaving`).
 */
export function ContextMenu({ x, y, items, onClose, label }: { x: number; y: number; items: MenuItem[]; onClose: () => void; label: string }) {
  const box = useRef<HTMLDivElement>(null);
  const [pos, setPos] = useState({ left: x, top: y });
  const [leaving, setLeaving] = useState(false);
  const shut = () => { if (folds()) setLeaving(true); else onClose(); };
  const close = useRef(shut); close.current = shut;
  const gone = useRef(onClose); gone.current = onClose;
  useLayoutEffect(() => {
    const dock = parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--dock-h')) || 0; // stay above the bar at the bottom
    // offset sizes: the opening animation scales the menu, which would measure it too small
    const w = box.current!.offsetWidth, h = box.current!.offsetHeight, vw = window.innerWidth, vh = window.innerHeight - dock;
    setPos({ left: Math.max(8, Math.min(x, vw - w - 8)), top: Math.max(8, Math.min(y, vh - h - 8)) });
  }, [x, y]);
  useEffect(() => {
    box.current?.focus({ preventScroll: true }); // the menu, not its first row: a row lit up before you point at it looks chosen
    const key = (e: KeyboardEvent) => {
      if (e.key === 'Escape') { e.preventDefault(); close.current(); return; }
      if (e.key !== 'ArrowDown' && e.key !== 'ArrowUp') return;
      e.preventDefault();
      const els = [...box.current!.querySelectorAll<HTMLElement>('[role=menuitem]')], i = els.indexOf(document.activeElement as HTMLElement);
      els[e.key === 'ArrowDown' ? (i + 1) % els.length : (i <= 0 ? els.length : i) - 1]?.focus();
    };
    const off = () => close.current();
    // scrolling a menu that is taller than the window must not close it
    const scroll = (e: Event) => { if (!(e.target instanceof Node && box.current?.contains(e.target))) close.current(); };
    window.addEventListener('keydown', key); window.addEventListener('resize', off); window.addEventListener('scroll', scroll, true);
    return () => { window.removeEventListener('keydown', key); window.removeEventListener('resize', off); window.removeEventListener('scroll', scroll, true); };
  }, []);
  useEffect(() => {
    if (!leaving) return;
    // the kit's popup says when the glass is back where it came from (`glassdone`); the plain fold-back is a fixed 300 ms
    const m = box.current, end = () => gone.current();
    m?.addEventListener('glassdone', end, { once: true });
    const t = window.setTimeout(end, document.documentElement.dataset.popup === 'kit' ? 3000 : 300);
    return () => { window.clearTimeout(t); m?.removeEventListener('glassdone', end); };
  }, [leaving]);
  return createPortal(
    <>
      {!leaving && <div className="fixed inset-0 z-[90]" onPointerDown={shut} onContextMenu={(e) => { e.preventDefault(); shut(); }} />}
      <div ref={box} role="menu" tabIndex={-1} aria-label={label} data-leaving={leaving ? '' : undefined} onContextMenu={(e) => e.preventDefault()}
        style={{ ...pos, transformOrigin: `${Math.max(0, x - pos.left)}px ${Math.max(0, y - pos.top)}px` }}
        className="bt-menu fixed z-[91] max-h-[calc(100dvh-1rem)] w-60 max-w-[calc(100vw-1rem)] overflow-y-auto overscroll-contain py-1 outline-none">
        <div data-glass-list>
          {items.flatMap((i) => [
            i.divider && <div key={`${i.key}-line`} role="separator" className="my-1 border-t border-line/60" />,
            <button key={i.key} role="menuitem" type="button" className={`flex w-full items-center gap-3 px-3 py-2 text-left text-sm ${i.danger ? 'text-bad' : ''}`} onClick={() => { if (leaving) return; shut(); i.onSelect(); }}>
              {i.icon}<span className="min-w-0 flex-1 truncate">{i.label}</span>
            </button>])}
        </div>
      </div>
    </>, document.body);
}
