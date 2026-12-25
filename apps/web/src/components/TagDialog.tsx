import { useState } from 'react';
import { Ban } from 'lucide-react';
import { Emoji } from '../lib/emoji.tsx';
import { api, type TagInfo } from '../lib/api.ts';
import { Dialog } from './Dialog.tsx';
import { EmojiPicker } from './EmojiPicker.tsx';
import { cn } from '../lib/cn.ts';

const COLORS = ['e10600', 'ff6a00', 'ffb020', 'f2dc3d', '7ac943', '2fb344', '12b5a5', '2fb8e8', '2f80ed', '5b5bf0', '8b5cf6', 'd63fa6', 'f43f5e', '8a8f98'];

/** Name, emoji and colour of one tag. The colour is what colours every note carrying the tag, so it should be easy to see. Renaming onto another tag merges them. */
export function TagDialog({ tag, onClose, onDone, implied }: { tag: TagInfo; onClose: () => void; onDone: () => void; /** a parent that only exists as the front of its sub-tags' names */ implied?: boolean }) {
  const [name, setName] = useState(tag.title);
  const [emoji, setEmoji] = useState(tag.emoji);
  const [color, setColor] = useState(tag.color);
  const [picking, setPicking] = useState(false);
  const [keep, setKeep] = useState(!!tag.keepTasks);
  const [retired, setRetired] = useState(!!tag.retired);
  const [error, setError] = useState('');
  async function save(e: React.FormEvent) {
    e.preventDefault(); setError('');
    try {
      const to = name.trim();
      if (to && to !== tag.title) await api.renameTag(tag.title, to);
      await api.styleTag(to || tag.title, { emoji, color, keepTasks: keep, retired });
      onDone();
    } catch (err) { setError((err as Error).message); }
  }
  return (
    <Dialog title={`Tag: ${tag.title}`} onClose={onClose}>
      <form onSubmit={save} className="space-y-4">
        <div className="flex items-end gap-3">
          <button type="button" className="btn tk-emoji !h-12 !w-12 !min-w-0 shrink-0 !p-0 text-2xl" aria-expanded={picking} aria-label={emoji ? 'Change the emoji' : 'Choose an emoji'} onClick={() => setPicking((p) => !p)}>{emoji ? <Emoji value={emoji} className="!h-8 !w-8" /> : '🙂'}</button>
          <label className="block min-w-0 flex-1 text-sm"><span className="mb-1.5 block font-medium">Name</span><input className="input !min-h-12" value={name} onChange={(e) => setName(e.target.value)} required autoFocus /></label>
        </div>
        <p className="!mt-2 text-xs text-muted">A dot makes a sub-tag: <code>work.reports</code> sits under <code>work</code>. Renaming a tag renames the tags under it too.</p>
        {picking && <div className="rounded-theme border border-line p-2"><EmojiPicker value={emoji} onPick={(u) => { setEmoji(u); setPicking(false); }} />{emoji && <button type="button" className="btn btn-ghost mt-2 text-xs" onClick={() => { setEmoji(''); setPicking(false); }}>No emoji</button>}</div>}
        <div className="space-y-2.5 text-sm">
          <div className="font-medium">Colour <span className="font-normal text-muted">(tints every note with this tag)</span></div>
          <div className="grid grid-cols-8 justify-items-center gap-y-2.5">
            {COLORS.map((c) => <button key={c} type="button" aria-label={`Colour #${c}`} aria-pressed={color === c} onClick={() => setColor(c)} className={cn('tk-swatch', color === c && 'is-on')} style={{ backgroundColor: `#${c}` }} />)}
            <label className={cn('tk-swatch tk-anycolour', color && !COLORS.includes(color) && 'is-on')} title="Another colour"><input type="color" aria-label="Other colour" value={`#${color || '808080'}`} onChange={(e) => setColor(e.target.value.slice(1))} /></label>
            <button type="button" aria-label="No colour" title="No colour" aria-pressed={!color} onClick={() => setColor('')} className={cn('tk-swatch flex items-center justify-center text-muted', !color && 'is-on')}><Ban size={18} /></button>
          </div>
        </div>
        <Tick on={keep} set={setKeep} label="Archived tasks stay tasks" note="Off: when you archive a task that has this tag, it is sent to the tag, so it is found there." />
        <Tick on={retired} set={setRetired} label="Don't offer this tag when adding tags" note="The notes that have it keep it and it stays in the list. Typing its exact name still adds it." />
        {error && <div role="alert" className="rounded-theme bg-bad/15 p-2.5 text-sm text-bad">{error}</div>}
        <div className="flex flex-wrap gap-2 pt-1"><button className="btn btn-accent">Save</button><button type="button" className="btn" onClick={onClose}>Cancel</button>
          <button type="button" className="btn ml-auto text-bad" onClick={async () => { if (confirm(implied ? `Remove "${tag.title}" and every tag under it from all their notes?` : `Remove the tag "${tag.title}" from all its notes? (Tags under it stay.)`)) { await api.deleteTag(tag.title, implied); onDone(); } }}>Delete tag</button></div>
      </form>
    </Dialog>
  );
}

function Tick({ on, set, label, note }: { on: boolean; set: (v: boolean) => void; label: string; note: string }) {
  return <label className="flex items-start gap-3 text-sm"><input type="checkbox" className="mt-0.5 shrink-0" checked={on} onChange={(e) => set(e.target.checked)} /><span><span className="block font-medium">{label}</span><span className="text-xs text-muted">{note}</span></span></label>;
}
