# توجيه الفرع

الفرع الثابت المعتمد هو `r-00-5313`. أي حساب أو أداة على `main`/`master` أو أي فرع آخر ينتقل إليه فوراً **قبل قراءة باقي الحالة أو تنفيذ أي أمر**:

```
git status && git branch -a
git fetch origin && git checkout r-00-5313 && git pull --ff-only
```

لو الفرع غير موجود محلياً: `git checkout -b r-00-5313 origin/r-00-5313`.
