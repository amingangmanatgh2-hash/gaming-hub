// Minimal module declarations for libraries without bundled TypeScript types.
declare module 'alpinejs' {
  const Alpine: {
    store(name: string, value?: unknown): unknown;
    data(name: string, factory: (...args: unknown[]) => unknown): void;
    start(): void;
    [key: string]: unknown;
  };
  export default Alpine;
}
declare module 'topojson-client' {
  export function feature(topology: unknown, object: unknown): unknown;
  export function mesh(topology: unknown, object?: unknown, filter?: unknown): unknown;
}
