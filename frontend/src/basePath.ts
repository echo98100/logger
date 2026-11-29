/**
 * 앱이 떠 있는 경로 (예: "/ci"). 루트면 "".
 * index.html 의 <base href> 에서 읽는다. 서버가 실행 시 값을 넣어 준다.
 */
export const basePath: string = new URL(document.baseURI).pathname.replace(/\/+$/, '')
