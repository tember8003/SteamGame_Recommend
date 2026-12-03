// Steam 리뷰 본문에 섞여 오는 서식(BBCode)을 지워 글자만 남긴다
// 백엔드는 Steam 이 준 원문을 그대로 저장하고 내려주므로, 서식을 글자로 바꾸는 일은 화면에서 한다
// 그래야 이미 저장된 리뷰도 다시 긁지 않고 바로 깨끗하게 보인다

// Steam 서식 도움말에 있는 태그만 다룬다, 리뷰 글에 원래 있는 대괄호([10/10] 같은 점수)는 건드리지 않기 위함이다
const TAGS = 'h1|h2|h3|b|u|i|strike|spoiler|noparse|url|list|olist|quote|code|table|tr|th|td'

// 이미지는 주소만 남아 읽을 거리가 없으므로 안의 글자까지 통째로 지운다
const IMAGE = /\[img(?:=[^\]]*)?\][\s\S]*?\[\/img\]/gi
// 목록 항목은 줄을 바꿔 하이픈으로 시작한다, 리뷰 맞히기 화면은 줄바꿈을 살려서 보여 준다
const LIST_ITEM = /\[\*\]/g
// 가로줄은 닫는 태그가 붙어 오기도 해서([hr][/hr]) 한 번에 줄바꿈 하나로 바꾼다
const RULE = /\[hr\](?:\[\/hr\])?/gi
// 여는 태그는 =값(링크 주소, 인용 작성자)이 붙을 수 있다, 값은 보이는 글자가 아니므로 함께 지운다
const OPEN_TAG = new RegExp(`\\[(?:${TAGS})(?:=[^\\]]*)?\\]`, 'gi')
const CLOSE_TAG = new RegExp(`\\[\\/(?:${TAGS})\\]`, 'gi')

export function stripSteamMarkup(text: string): string {
  return text
    .replace(IMAGE, '')
    .replace(LIST_ITEM, '\n- ')
    .replace(RULE, '\n')
    .replace(OPEN_TAG, '')
    .replace(CLOSE_TAG, '')
    // 태그를 지우며 생긴 줄 끝 공백과 지나치게 많은 빈 줄을 정리한다
    .replace(/[ \t]+\n/g, '\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim()
}
