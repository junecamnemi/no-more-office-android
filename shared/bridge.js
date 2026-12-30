(function (engine) {
    if (engine.nmo) return;
    const saved = engine.afterSave;
    const api = {copy: false, turned: false};
    engine.afterSave = function (ok) {
        const result = saved.call(this, ok && !api.copy);
        // PDF 는 저장한 뒤 화면을 한 번 더 만져야 '고침' 표시가 꺼진다. 바로 다시 헤아린다.
        if (ok && !api.copy && engine.kind === "pdf") Asc.editor.CheckChangedDocument();
        return result;
    };
    api.snapshot = function (enabled) { api.copy = !!enabled; };
    api.state = function () { return engine.getState(); };
    api.compose = function (text) { return engine.setComposingText(text); };
    api.commit = function () { return engine.finishComposingText(); };
    engine.nmo = api;
    if (engine.kind === "pdf") {
        // '텍스트 편집'(쪽의 글을 글상자로 바꾸기)은 한글 PDF 의 글을 모두 깨뜨린 채 저장한다. 막으면 단추도 숨는다.
        engine.canEditPage = function () { return false; };
        turnedPages();
    } else if (Asc.editor.wbModel) {
        try { api.filled = blankFormulas(Asc.editor.wbModel); } catch (e) { api.filled = String(e); }
    }

    // 계산한 값 없이 만들어진 xlsx(웹 시스템이나 스크립트가 뽑은 표)는 첫 고침 전까지 식 칸이 비어 보인다.
    // 값이 빈 식이 있을 때만 그 식을 계산해 보여 준다. 고친 것으로 치지 않으므로 파일은 그대로다.
    function blankFormulas(model) {
        const blank = [];
        model.forEach(function (sheet) {
            const cells = [];
            sheet.getAllFormulas(cells, true);
            cells.forEach(function (item) {
                if (item.f && item.r !== undefined && sheet.getCell3(item.r, item.c).getValueWithoutFormat() === "") blank.push(item.f);
            });
        });
        if (blank.length) {
            model.dependencyFormulas.notifyChanged(blank);
            model.dependencyFormulas.calcTree();
        }
        return blank.length;
    }

    // 돌려 저장된 PDF 쪽(/Rotate 90·180·270; 스캔한 문서에 흔하다).
    // 이 앱의 화면과 손가락 자리는 '바로 선 쪽'의 밀리미터인데 sdkjs 의 저장은 '돌리기 전 쪽'의
    // 자리를 적는다. 그대로 두면 서명이 저장한 파일에서 다른 자리에 옆으로 누워 들어간다.
    // 편집하는 동안에는 바로 선 쪽으로 다루고, 저장하는 동안만 자리와 각도를 바꿨다가 되돌린다.
    function turnedPages() {
        const viewer = Asc.editor.DocumentRenderer, doc = Asc.editor.getPDFDoc();
        const all = function () { return viewer.file.pages; };
        all().forEach(function (page) {
            const angle = (((page.Rotate || 0) % 360) + 360) % 360;
            if (!angle) return;
            page.nmoTurn = angle;
            page.Rotate = 0;
            api.turned = true;
        });
        if (!api.turned) return;
        viewer.recalculatePlaces();
        viewer.width = viewer.documentWidth;
        viewer.height = viewer.documentHeight;
        viewer.updatePageDetector();
        viewer.UpdateDrDocDrawingPages();
        doc.UpdatePagesTransform();

        function refresh(drawing) {
            ["handleUpdatePosition", "handleUpdateRot"].forEach(function (name) { if (drawing[name]) drawing[name](); });
            const info = drawing.recalcInfo;
            if (info) info.recalculateTransform = info.recalculateTransformText = info.recalculateBounds = true;
            drawing.SetNeedRecalc(true, true);
        }

        const save = engine.savePdf;
        engine.savePdf = function () {
            const undo = [];
            try {
                all().forEach(function (page, index) {
                    const angle = page.nmoTurn, info = viewer.pagesInfo.pages[index];
                    if (!angle || !info) return;
                    if ((info.annots || []).some(function (annot) { return annot.IsNeedWriteOnSave(); }))
                        throw new Error("돌린 쪽의 주석은 저장할 수 없음 " + index);
                    const width = engine.getPageWidth(index), height = engine.getPageHeight(index);
                    page.Rotate = angle;
                    undo.push(function () { page.Rotate = 0; });
                    (info.drawings || []).forEach(function (drawing) {
                        const frame = drawing.spPr.xfrm, x = frame.offX, y = frame.offY, rot = frame.rot;
                        const cx = x + frame.extX / 2, cy = y + frame.extY / 2;
                        const place = angle === 90 ? [cy, width - cx] : angle === 180 ? [width - cx, height - cy] : [height - cy, cx];
                        undo.push(function () { frame.offX = x; frame.offY = y; frame.rot = rot; refresh(drawing); });
                        frame.offX = place[0] - frame.extX / 2;
                        frame.offY = place[1] - frame.extY / 2;
                        frame.rot = (((rot || 0) - angle * Math.PI / 180) % (2 * Math.PI) + 2 * Math.PI) % (2 * Math.PI);
                        refresh(drawing);
                    });
                });
                return save.call(engine);
            } finally {
                undo.reverse().forEach(function (step) { step(); });
                doc.RecalculateAll();
            }
        };
    }
})(eoEngine);
