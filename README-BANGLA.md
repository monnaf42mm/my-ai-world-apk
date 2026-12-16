# My AI World v1.0 — Termux + GitHub দিয়ে APK বানানো

## ধাপ ১: GitHub-এ রিপো বানাও
github.com-এ গিয়ে নতুন রিপো বানাও, নাম: `my-ai-world-apk` (Public রাখো, README যোগ করো না)

## ধাপ ২: Termux-এ এই কমান্ডগুলো একটা একটা করে কপি-পেস্ট করো
ZIP ফাইলটা ফোনের Download ফোল্ডারে থাকতে হবে।

```
cd ~
termux-setup-storage
ZIP=$(ls -t ~/storage/downloads/my-ai-world-github-apk.zip | head -1)
unzip -o "$ZIP" -d ~
cd ~/my-ai-world-project
git init
git branch -M main
git add .
git commit -m "My AI World v1.0"
git remote add origin https://github.com/monnaf42mm/my-ai-world-apk.git
git push -u origin main
```

push-এর সময় username চাইলে `monnaf42mm`, password-এর জায়গায় তোমার GitHub token বসাও (token কখনো চ্যাটে দিও না)।

## ধাপ ৩: APK ডাউনলোড
GitHub রিপো → Actions ট্যাব → Build শেষ হলে (৩-৫ মিনিট) → Releases থেকে `app-debug.apk` ডাউনলোড করে ইনস্টল করো।
অ্যাপের ভিতরে সেটিংস → আপডেট দেখো বোতামেও Release পেজ খুলবে।

## পরের আপডেট
নতুন ZIP এলে আবার unzip করে একই ফোল্ডারে:
```
cd ~/my-ai-world-project
git add .
git commit -m "My AI World update"
git push
```
