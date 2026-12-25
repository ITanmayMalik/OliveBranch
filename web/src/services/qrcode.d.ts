// The part of the qrcode package the invite sheet uses. The package ships no types.
declare module "qrcode" {
  export function create(text: string, options?: { errorCorrectionLevel?: "L" | "M" | "Q" | "H" }): {
    modules: { size: number; data: ArrayLike<number | boolean> };
  };
}
