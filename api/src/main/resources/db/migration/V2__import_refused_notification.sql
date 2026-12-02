alter table notification_occurrences drop constraint notification_occurrences_reason_check;
alter table notification_occurrences add constraint notification_occurrences_reason_check
    check (reason in ('TAX_DETECTED', 'TAX_DUE', 'TAX_OVERDUE', 'DELAYED', 'STALLED', 'CLAIM_WINDOW', 'IMPORT_REFUSED'));
