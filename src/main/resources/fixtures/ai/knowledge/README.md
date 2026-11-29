# 피부 자료 검색 fixture

`AI_MODE=fixture`에서 `POST /api/v1/knowledge/search`가 돌려주는 AI 응답이다. 손으로 쓴 값이 아니라
skincare-ai `fix/ai-response-flow` `315d3bc`의 `server/knowledge.py` `retrieve()`를 저장소 DB
(`configs/skin_knowledge.sqlite3`, `asOf` 2026-11-24)로 실행한 기록이다(2026-11-29). 모델 문단 선택은 쓰지 않아
`origin`은 `retrieved`다.

| 파일 | kind | 실행한 검색어 |
|---|---|---|
| `guide.response.json` | guide | 보습제는 어떻게 고르나요? |
| `research.response.json` | research | 아토피 세라마이드 |
| `label.response.json` | label | 산화아연 자외선차단제 |

fixture는 검색어와 무관하게 kind별로 같은 응답을 준다. AI 응답 형식이 바뀌면 같은 방법으로 다시 기록하고
`AiResponseParserTest`를 돌린다. 출처 문장·링크는 공개 자료 요약이며 개인 진단이나 성분 효능 판정이 아니다.
