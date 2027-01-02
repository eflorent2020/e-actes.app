/** Imports Vite en texte brut (`?raw`), p. ex. le texte intégral de la licence AGPLv3. */
declare module '*?raw' {
  const content: string;
  export default content;
}

/** Feuilles de style importées paresseusement (Vite les injecte), p. ex. celle d'uPlot dans les graphiques admin. */
declare module '*.css';
