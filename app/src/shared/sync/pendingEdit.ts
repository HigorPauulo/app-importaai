// Uma edição pendente mantém o identificador até a confirmação do servidor (CT-63).
export const pendingEdit = `sync_state = 'PENDING',
  mutation_id = coalesce(case when sync_state = 'PENDING' then mutation_id end, ?)`;
