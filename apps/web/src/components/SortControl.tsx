import { ArrowDown, ArrowDownUp, ArrowUp } from 'lucide-react';
import { SORT_COLUMNS, sortColumn } from '../lib/views.ts';
import type { SortId } from '../lib/settings.ts';
import { Select } from './Select.tsx';

/** The order of a list as ONE small control, as in TurboMusic (its ListToolbar): what to sort by, joined to the direction arrow. */
export function SortControl({ sort, onSort, label }: { sort: SortId; onSort: (s: SortId) => void; label: string }) {
  const col = sortColumn(sort), up = sort === col.asc, other = up ? col.desc : col.asc;
  const words = !other ? 'Your own order: drag items to change it' : up ? col.up : col.down;
  return (
    <div className="bt-btngroup bt-sortctl flex shrink-0 items-stretch gap-px" role="group" aria-label={label}>
      <Select className="bt-sortsel !h-8 !min-h-0 !w-auto min-w-[7.5rem] !rounded-r-none !py-0 !text-xs" aria-label="Sort by" value={col.id} onChange={(v) => { if (v !== col.id) onSort(SORT_COLUMNS.find((c) => c.id === v)!.first); }} options={SORT_COLUMNS.map((c) => ({ value: c.id, label: c.label }))} />
      <button type="button" className="btn !h-8 !min-h-0 !rounded-l-none !px-2" disabled={!other} onClick={() => other && onSort(other)} aria-label={other ? `${words}: turn round` : words} title={words}>
        {!other ? <ArrowDownUp size={15} /> : up ? <ArrowUp size={15} /> : <ArrowDown size={15} />}
      </button>
    </div>
  );
}
