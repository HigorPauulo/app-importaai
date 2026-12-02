// O SQLite exige recriar a tabela para ampliar o CHECK. Conserva o retrato já disponível offline.
export const importRefusedStatus = `
alter table purchase_states rename to purchase_states_v1;

create table purchase_states (
    purchase_id   text primary key references purchases (id) on delete cascade,
    status        text not null check (status in (
                      'AWAITING_POSTING', 'INTERNATIONAL_TRANSIT', 'IN_BRAZIL', 'IMPORT_REFUSED', 'DELIVERED', 'RETURNED')),
    flags         text not null default '[]' check (json_valid(flags)),
    current_stage text,
    last_event_at text,
    computed_at   text not null
);

insert into purchase_states (purchase_id, status, flags, current_stage, last_event_at, computed_at)
select purchase_id, status, flags, current_stage, last_event_at, computed_at from purchase_states_v1;

drop table purchase_states_v1;
`;
