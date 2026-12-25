import { useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { CalendarClock, CheckSquare, ChevronDown, Eye, EyeOff, FileText, Pencil, Tag, X } from 'lucide-react';
import { Emoji } from '../lib/emoji.tsx';
import { cn } from '../lib/cn.ts';
import { useArrivals } from '../lib/arrivals.ts';
import { useIndicator } from '../lib/indicator.ts';
import type { TagInfo } from '../lib/api.ts';
import type { RailTag } from '../lib/tagTree.ts';
import type { HomeFilter, Scope } from '../lib/views.ts';

/**
 * The left column of Home: the Tasks list (what has a checkbox), every note, what is due soon, then your tags (with their emoji and colour).
 * One click switches what Home shows. On a phone it lies down into a strip of chips above the list. A tag also matches the tags nested under it
 * ("work" shows "work.reports"). Its height stops above the dock, so the last tags can always be reached.
 */
export function TagRail({ tags, filter, onScope, onTag, onEditTag, counts, archive, showAll, onShowAll }: {
  /** the "show all tags" toggle (temporary: it is not saved) */ showAll: boolean; onShowAll: (v: boolean) => void;
  tags: RailTag[]; filter: HomeFilter; /** the Archive: no "Due soon" (finished things are not due) */ archive?: boolean; onScope: (s: Scope) => void; onTag: (t: string) => void; onEditTag: (t: TagInfo) => void; counts: { list: number | null };
}) {
  const arrived = useArrivals(tags.map((t) => t.title));
  const [sheet, setSheet] = useState(false), [tall, setTall] = useState(false); // phones: all the tags in a sheet from the bottom of the screen
  const current = filter.tag ? tags.find((t) => t.title === filter.tag) : undefined;
  const toggle = (cls: string) => <button type="button" onClick={() => onShowAll(!showAll)} aria-pressed={showAll} title="Also show tags with nothing in them here (not saved)" className={cn('inline-flex items-center gap-1 rounded px-1.5 py-0.5 normal-case tracking-normal hover:text-fg', showAll && 'text-accent', cls)}>{showAll ? <Eye size={12} /> : <EyeOff size={12} />}Show all</button>;
  const on = (s: Scope) => !filter.tag && filter.scope === s;
  const every: { id: Scope; label: string; icon: typeof Tag; n?: number | null }[] = [
    { id: 'list', label: archive ? 'Old Tasks' : 'Tasks', icon: CheckSquare, n: counts.list }, { id: 'all', label: 'All notes', icon: FileText }, { id: 'due', label: 'Due soon', icon: CalendarClock },
  ];
  const scopes = every.filter((s) => !(archive && s.id === 'due'));
  // the same links and the same gliding pill as the app's own side bar, so every style draws the column the way it draws that one
  const col = useIndicator<HTMLElement>(`${filter.scope}|${filter.tag ?? ''}|${archive}|${tags.map((t) => t.title).join()}`);
  // the sheet follows the finger: up fills the screen, down puts it away
  const pull = useRef<number | null>(null), [pulled, setPulled] = useState(0);
  const shut = () => { setSheet(false); setTall(false); };
  const letGo = () => { if (pulled < -50) setTall(true); else if (pulled > 70) { if (tall) setTall(false); else shut(); } pull.current = null; setPulled(0); };
  const grip = {
    onPointerDown: (e: React.PointerEvent) => { if ((e.target as Element).closest('button')) return; pull.current = e.clientY; e.currentTarget.setPointerCapture(e.pointerId); },
    onPointerMove: (e: React.PointerEvent) => { if (pull.current !== null) setPulled(e.clientY - pull.current); }, onPointerUp: letGo, onPointerCancel: letGo,
  };
  const none = archive ? 'Nothing archived is filed under a tag.' : 'Notes you send to tags show up here.';
  return (<>
    <div role="group" aria-label="Tasks and tags" className="bt-btngroup tk-strip flex min-w-0 lg:hidden">
      {scopes.map((s) => <button key={s.id} type="button" onClick={() => onScope(s.id)} aria-pressed={on(s.id)} className="btn"><span className="truncate">{s.label}</span>{s.n ? <span className="text-xs opacity-70">{s.n}</span> : null}</button>)}
      <button type="button" onClick={() => setSheet(true)} aria-haspopup="dialog" aria-pressed={!!current} className="btn"><span className="min-w-0 truncate">{current ? current.title.split('.').pop() : 'Tags'}</span><ChevronDown size={14} className="shrink-0 opacity-70" /></button>
    </div>
    <nav ref={col} aria-label="Tasks and tags" className="tk-rail hidden min-w-0 flex-col gap-0.5 overflow-y-auto overflow-x-hidden lg:sticky lg:top-20 lg:flex lg:self-start" style={{ maxHeight: 'calc(100dvh - 6.5rem - var(--dock-h, 0px))' }}>
      <span className="bt-ind" aria-hidden />
      {scopes.map((s) => (
        <button key={s.id} type="button" onClick={() => onScope(s.id)} aria-current={on(s.id) ? 'page' : undefined} className="bt-nav flex w-full shrink-0 items-center gap-2 text-left text-sm">
          <s.icon size={15} className="shrink-0" /><span className="min-w-0 flex-1 truncate">{s.label}</span>{s.n ? <span className="text-xs opacity-70">{s.n}</span> : null}
        </button>))}
      <div className="mb-0.5 mt-3 flex items-center gap-1.5 px-2.5 text-[11px] font-semibold uppercase tracking-wider text-muted"><Tag size={12} />Tags<span className="flex-1" />{toggle('text-[11px] font-medium')}</div>
      {tags.map((t) => {
        const depth = t.title.split('.').length - 1, sel = filter.tag === t.title; // the tags column shows the tag's OWN colour only (a sub-tag does not borrow its parent's here)
        return (
          <div key={t.title} className={cn('group relative flex w-full shrink-0 items-center', arrived.has(t.title) && 'tk-arrive')}>
            <button type="button" onClick={() => onTag(sel ? '' : t.title)} aria-current={sel ? 'page' : undefined} title={t.title} className="bt-nav tk-tag flex w-full items-center gap-2 text-left" style={{ fontSize: 'var(--rail-text, 0.875rem)' }}>
              {t.color && <span aria-hidden className="tk-tint" style={{ background: `#${t.color}` }} />}
              {t.emoji && <span className="inline-flex shrink-0 items-center" style={{ fontSize: 'var(--rail-emoji, 1.25rem)', lineHeight: 1 }}><Emoji value={t.emoji} /></span>}
              <span className="min-w-0 flex-1 truncate" style={{ paddingLeft: `${depth * 0.75}rem` }}>{depth > 0 && <span aria-hidden className="opacity-60">– </span>}{t.title.split('.').pop()}</span><span className="text-xs opacity-70">{t.total}</span>
            </button>
            <button type="button" className={cn('absolute right-1.5 z-[2] rounded-full p-1.5 opacity-70 hover:opacity-100', sel ? 'block' : 'hidden group-focus-within:block group-hover:block')} onClick={() => onEditTag(t)} aria-label={`Edit tag ${t.title}`} title="Emoji, colour, name"><Pencil size={13} /></button>
          </div>);
      })}
      {!tags.length && <p className="px-2.5 text-xs text-muted">{none}</p>}
    </nav>
    {sheet && createPortal(
      <div className="fixed inset-0 z-[80] flex items-end bg-black/50" onMouseDown={(e) => e.target === e.currentTarget && shut()}>
        <div role="dialog" aria-modal="true" aria-label="Tags" className={cn('bt-window tk-sheet flex w-full flex-col', tall && 'tk-tall')} style={pulled ? { transform: `translateY(${Math.max(pulled, tall ? 0 : -40)}px)` } : undefined}>
          <div className="tk-sheethead shrink-0" {...grip}>
            <span aria-hidden className="tk-grab" />
            <div className="flex items-center gap-2"><h2 className="flex-1">Tags</h2>
              <button type="button" className="btn" aria-pressed={showAll} title="Also show tags with nothing in them here (not saved)" onClick={() => { onShowAll(!showAll); setTall(!showAll); }}>{showAll ? <Eye size={15} /> : <EyeOff size={15} />}Show all</button>
              <button type="button" className="bt-close" aria-label="Close" onClick={shut}><X size={18} /></button></div>
          </div>
          <div className="tk-tiles grid min-h-0 flex-1 auto-rows-min grid-cols-2 gap-1.5 overflow-y-auto">
            {current && <button type="button" className="btn col-span-2 !min-h-12 justify-center" onClick={() => { onTag(''); shut(); }}><X size={15} />Stop filtering by {current.title.split('.').pop()}</button>}
            {tags.map((t) => {
              const depth = t.title.split('.').length - 1, sel = filter.tag === t.title;
              return (
                <div key={t.title} className="relative min-w-0">
                  <button type="button" aria-pressed={sel} onClick={() => { onTag(sel ? '' : t.title); shut(); }} className="card tk-tile flex w-full items-center gap-2 text-left text-sm">
                    {t.color && <span aria-hidden className="tk-tint" style={{ background: `#${t.color}` }} />}
                    {t.emoji ? <span className="inline-flex shrink-0 items-center text-xl"><Emoji value={t.emoji} /></span> : null}
                    <span className="min-w-0 flex-1 truncate">{depth > 0 && <span className="opacity-60">– </span>}{t.title.split('.').pop()}</span><span className="text-xs opacity-70">{t.total}</span>
                  </button>
                  <button type="button" className="absolute right-1.5 top-1/2 -translate-y-1/2 rounded-full p-2.5 opacity-70" onClick={() => { shut(); onEditTag(t); }} aria-label={`Edit tag ${t.title}`}><Pencil size={14} /></button>
                </div>);
            })}
            {!tags.length && <p className="col-span-2 py-6 text-center text-sm text-muted">{none}</p>}
          </div>
        </div>
      </div>, document.body)}
  </>);
}
