import { configureStore } from '@reduxjs/toolkit';
import caseReducer from './caseSlice';

export const store = configureStore({
  reducer: {
    cases: caseReducer,
  },
});

export type RootState = ReturnType<typeof store.getState>;
export type AppDispatch = typeof store.dispatch;
