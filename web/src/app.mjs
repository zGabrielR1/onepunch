import { createContext, useContext } from "react";

/** { state, store, catalog, templates, notify, attempt, begin } */
export const AppContext = createContext(null);
export const useApp = () => useContext(AppContext);
