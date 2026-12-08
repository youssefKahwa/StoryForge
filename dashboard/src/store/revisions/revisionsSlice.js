import { createAction, createSlice } from '@reduxjs/toolkit';

export const fetchTimeline = createAction('revisions/fetchTimeline');
export const fetchRevisions = createAction('revisions/fetch');
export const addRevision = createAction('revisions/add');
export const deleteRevision = createAction('revisions/delete');
export const applyRevisions = createAction('revisions/apply');
export const fetchParts = createAction('revisions/fetchParts');
/** action: change, again, keep, back or versions/<number>/restore. */
export const partAction = createAction('revisions/partAction');

const revisionsSlice = createSlice({
  name: 'revisions',
  initialState: {
    runId: null, timeline: null, items: [], parts: null,
  },
  reducers: {
    setTimeline: (state, { payload }) => {
      if (state.runId !== payload.runId) state.items = [];
      state.runId = payload.runId;
      state.timeline = payload.timeline;
    },
    setRevisions: (state, { payload }) => {
      if (state.runId !== payload.runId) state.timeline = null;
      state.runId = payload.runId;
      state.items = payload.items;
    },
    setParts: (state, { payload }) => {
      state.parts = payload;
    },
  },
});

export const { setTimeline, setRevisions, setParts } = revisionsSlice.actions;

export const selectTimeline = (runId) => (state) => (state.revisions.runId === runId ? state.revisions.timeline : null);
export const selectRevisions = (runId) => (state) => (state.revisions.runId === runId ? state.revisions.items : []);

export const selectParts = (runId) => (state) => {
  const { parts } = state.revisions;
  return parts && parts.runId === runId ? parts.data : null;
};

export default revisionsSlice.reducer;
