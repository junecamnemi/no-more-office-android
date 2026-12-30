# NMO 편집기 연결 규약

Android는 Euro-Office의 Kotlin 편집 화면과 JNI, sdkjs를 사용한다. 별도 WebView가 없다. 편집기 인스턴스마다 eoEngine 초기화 뒤 bridge.js를 한 번 실행한다. Android의 prepare.py가 이 파일을 앱 자산으로 복사한다. Android의 실제 도구 막대와 입력 처리는 editors-android의 네이티브 구현이다. touch.css는 iOS 등 HTML을 쓰는 호스트가 사용할 수 있는 선택적 스타일이다. ko.tsv는 원문과 번역을 등호로 구분한 공용 보완 사전이다.

## 공용 스크립트

- eoEngine.nmo.snapshot(true)를 호출한 뒤 엔진의 임시 파일 내보내기를 수행하고 finally에서 snapshot(false)를 호출한다. 이 동안 afterSave의 성공 플래그를 거짓으로 전달해 작업 사본의 변경 상태를 유지한다. 한 문서의 저장과 편집은 직렬화한다. 일반 저장에는 사용하지 않는다.
- PDF 는 저장이 성공하면 CheckChangedDocument()로 '고침' 표시를 바로 다시 헤아린다. 부르지 않으면 화면을 한 번 더 만지기 전까지 저장 안 된 문서로 보인다.
- PDF 의 canEditPage 는 늘 거짓이다. 엔진의 '텍스트 편집'(쪽의 글을 글상자로 바꾸기)이 한글 PDF 의 글을 모두 깨뜨린 채 저장하기 때문이다. 고치기 전에는 다시 켜지 않는다.
- 돌려 저장된 PDF 쪽(/Rotate 90·180·270)은 편집하는 동안 바로 선 쪽으로 다루고(page.nmoTurn 에 원래 각도, page.Rotate 는 0), savePdf 를 부르는 동안만 그림의 자리와 각도를 원래 좌표로 바꿨다가 되돌린다. 이런 쪽의 주석은 바꾸지 못하므로 저장에서 예외를 낸다. 호스트는 eoEngine.nmo.turned 가 참이면 펜·글상자·메모를 숨기고 서명과 그림만 둔다.
- 값이 비어 있는 식이 든 xlsx(웹 시스템이나 스크립트가 만든 파일)는 열 때 그 식만 계산한다. 개수는 eoEngine.nmo.filled 다. 실행 취소 기록을 남기지 않으므로 고친 문서가 되지 않는다.
- state()는 eoEngine.getState() 결과를 반환한다. compose(text)는 현재 조합 문자열 전체를 setComposingText에 넘긴다. commit()은 finishComposingText로 조합을 마친다. IME가 조합하지 않은 확정 문자열을 주면 호스트가 편집기 삽입 함수를 호출한다. Android에서는 원래 EditorDocument가 동일한 엔진 함수를 직접 부른다.
- .nmo-tools 안에 button을 두고 토글은 aria-pressed를 갱신한다. .nmo-page는 확대와 이동 영역이다. 네이티브 컨트롤은 키보드와 안전 영역을 제외한 좌표에서 선택 영역과 커서를 보이게 한다.

## 앱이 제공할 함수와 동작

다음 이름은 플랫폼 간 대응을 위한 인터페이스다. JavaScript 전역에 파일 접근 권한을 노출하지 않는다.

| 호스트 함수 | 동작 | Android 구현 |
|---|---|---|
| pickDocument(), importCopy(uri) | 시스템 선택기와 외부 열기, 크기 검사, 전용 사본 생성 | Home.receive |
| createDocument(type), recent() | 템플릿 열기와 최근 목록 | Home.showList |
| open(path), execute(script), close() | 문서 단위로 엔진 준비, 직렬 명령 처리, 자원 해제 | EditorEngine, EditorDocument |
| renderPage(page, rect, scale), invalidate(rect) | 픽셀을 그려 화면 갱신 | 원본 편집기 뷰 |
| pointer(event), pinch(scale, center), keyboardInsets(rect) | 문서 좌표와 화면 좌표 변환 및 커서 노출 | 원본 편집기 뷰, BaseEditorActivity |
| setComposingText(text), finishComposingText(), commitText(text), deleteBackward() | 조합 갱신과 확정, 삭제 | Android InputConnection |
| save(tempPath, format), publish(temp, dest) | 임시 출력 검증 후 로컬 사본 원자 교체, 실패 시 오류 반환 | EditorDocument.save, Storage.publish |
| snapshot(), listDrafts(), recover(id) | 초안 저장, 복구 시 새 사본 생성 | Storage.snapshot, Home |
| exportCopy(format), saveAs(name), share(file) | 형식 변환, 시스템 저장 및 사용자 선택 공유 | BaseEditorActivity, FileUi, Home.options |
| confirmExit(), showError(message) | 변경 내용과 저장 실패 안내 | BaseEditorActivity, Home |

## 한글 문서와 iOS

HWPX 저장은 원본, 열자마자 내보낸 DOCX(처음), 지금 내보낸 DOCX(지금) 셋을 견줘 고친 글만 원본 XML 의 글 조각에 넣는다. 계산은 HangulMerge.kt(안드로이드 부품 없음, PC 에서도 시험), 파일 처리는 Hangul.kt 다.

1. 처음과 지금을 표·줄·칸·문단의 자리 이름으로 견준다. 자리, 문단 모양, 글자 모양, 그림, 링크 주소, 머리말·각주·메모가 하나라도 다르면 거절한다. 쪽 번호·쪽 수 칸의 값은 배치에 따라 저절로 바뀌므로 비우고 견준다.
2. 고친 글을 원본의 같은 자리에 넣는다. 자리는 글이 있는 문단의 차례로 짝짓는다. 줄 배치 정보(linesegarray)는 지운다. 나머지 XML 은 글자 그대로 둔다.
3. 만든 파일을 변환기(x2t)로 다시 읽어 화면의 글과 같을 때만 저장으로 친다.

거절 번호: -701 줄·표의 짜임이 바뀜, -702 글자나 문단의 모양이 바뀜, -703 글이 아닌 것이 바뀜, -704 제자리를 확인하지 못함, -705 저장본을 다시 열지 못함, -706 PDF 쪽을 잘라냈거나 시작점을 옮겨 넣은 것이 밀림. 거절하면 원래 파일은 바이트까지 그대로다. 화면은 워드 사본을 권한다. HWP 의 '글자만 HWPX로 저장'은 본문을 빈 HWPX 에 문단으로 넣고 다시 읽어 확인한다. 초안 복구 형식은 둘 다 DOCX다.

iOS에는 동일한 ZIP/XML 처리를 Swift 또는 정적 컴파일한 모듈로 이식할 수 있다. 이 부분에 JIT나 외부 서버는 필요하지 않다. Android V8 바이너리나 JNI를 iOS에서 재사용할 수 있다고 가정하지 않는다. iOS 쪽에서 허용된 JavaScript 런타임과 호환되는 편집기 빌드, 파일 선택 권한, IME 연결을 별도로 검증해야 한다. 이 작업에서 iOS 빌드와 실행은 하지 않았다.
