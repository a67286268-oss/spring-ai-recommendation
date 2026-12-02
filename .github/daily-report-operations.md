# 일일 리포트 운영

- `main`의 **Create Daily Report** 워크플로는 월~금 17:00 KST에 예약된다. 평일 공휴일에도 게시하며, 마지막 예약일은 2026년 12월 29일이다. 토·일과 종료일 이후에는 수동 실행도 게시를 건너뛴다.
- 첫 예약 실행 후 **Actions → Create Daily Report**에서 성공과 게시글 URL을 확인하고, Discussions의 **일일 리포트** 카테고리에서 날짜와 제목을 확인한다.
- 예약 실행은 지연되거나 누락될 수 있다. 게시글이 없는 경우 해당 날짜의 KST 자정 전에 **Run workflow**의 브랜치를 `main`으로 선택하고 **dry_run**을 끈 채 실행한다. 자정을 넘긴 실행은 실행일의 KST 날짜를 사용하며, 종료일 이후에는 게시하지 않는다.
- **dry_run**을 켜면 게시 가능 여부와 제목·본문을 로그에서 확인할 수 있다. 기본값은 켜짐이다. 미리보기는 Discussions API를 호출하지 않는다.
- 게시 실패 시 Actions 로그에서 GraphQL 오류와 게시글 URL 확인 결과를 확인한다. 생성 결과가 불명확하면 실제 카테고리를 확인한 후 당일에만 수동 재실행한다. 워크플로가 실행되는 동안 같은 날짜의 글을 직접 게시하지 않는다.
- 마지막 게시 확인 후 **Actions → Create Daily Report → … → Disable workflow**를 선택한다. 종료일을 바꿀 때는 `.github/scripts/create-daily-report.py`의 `END_DATE`를 수정한다.

같은 저장소에 게시하며, 워크플로의 `GITHUB_TOKEN`에 `contents: read`와 `discussions: write`를 선언한다. 게시 권한 오류가 발생하면 관리자가 저장소의 Discussions와 Actions 사용 가능 여부를 확인한다.

로컬 검증은 시간대를 지원하는 Python 3.9 이상에서 `python -B -m unittest discover -s .github/scripts -v`로 실행한다.
