/// <reference types="vite/client" />

declare module 'docx-preview' {
  export interface Options {
    className?: string
    inWrapper?: boolean
    ignoreWidth?: boolean
    ignoreHeight?: boolean
    ignoreFonts?: boolean
    breakPages?: boolean
    ignoreLastRenderedPageBreak?: boolean
    experimental?: boolean
    trimXmlDeclaration?: boolean
    debug?: boolean
    useBase64URL?: boolean
    renderHeaders?: boolean
    renderFooters?: boolean
    renderFootnotes?: boolean
    renderEndnotes?: boolean
  }
  export function renderAsync(
    data: Blob | ArrayBuffer | Uint8Array,
    bodyContainer: HTMLElement,
    styleContainer?: HTMLElement,
    options?: Options
  ): Promise<HTMLElement>
}
