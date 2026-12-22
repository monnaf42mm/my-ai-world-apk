# My AI World v9.6 — Orbit home

- মাঝখানের ঘূর্ণি বল ঘোরে, Chat/Memory/History/Settings চারটা বাটন বলের চারদিকে ঘোরে; লেখা সোজা থাকে, চাপ দিলে আগের পেজই খোলে।
- হোমের লেখা/কার্ড কাটা পড়া ঠিক করা হয়েছে। v9.5-এর সবকিছু আছে।
- Commit message: `Orbit home v9.6`

# My AI World v9.5 — অ্যাপ বানাও

- হোমের Quick actions-এ “অ্যাপ বানাও” পেজ, টুল একটা একটা করে নম্বর দিয়ে সাজানো:
  ১ ক্যালকুলেটর, ২ টু-ডু লিস্ট, ৩ নোটপ্যাড, ৪ তাসবিহ কাউন্টার, ৫ কুইজ গেম, ৬ কালার প্যালেট, ৭ নিজের আইডিয়া।
- সব টুল ফ্রি, অ্যাপের ভিতরেই চলে। ফোনে পুরো APK বানানো যায় না — বড় অ্যাপের আইডিয়া Muse-কে পাঠালে ZIP বানিয়ে দেবে।
- v9.4-এর সবকিছু আছে (নতুন হোম, Live voice, Connections, ছবি, ৭ দিনের আবহাওয়া, আগের হোম, লাইরা/প্রেমিকা আলাদা)।
- Commit message: `App maker v9.5`

# My AI World v9.4 — Nova home

- নতুন হোম: ঘূর্ণি বল, Chat/Memory/History/Settings, Quick actions, আজকের কাজ, সব ফিচার।
- Live voice, Connections (Groq/Gemini/OpenAI), ছবির পেজ, ৭ দিনের আবহাওয়া (উল্লাপাড়া) আলাদা পেজে।
- আগের হোমের কার্ড “আগের হোম” পেজে আছে, কিছু মুছেনি। লাইরা আর প্রেমিকা আলাদা।
- Commit message: `Nova home v9.4`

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

## সাইনিং keystore (v1.8 থেকে)
- `android/app/my-ai-world.keystore` ফাইলটা অ্যাপের স্থায়ী সাইনিং চাবি। এটা থাকায় প্রতিটা আপডেট আগেরটার ওপর ইনস্টল হবে, আনইনস্টল লাগবে না।
- এই ফাইলটা কখনো মুছো না / বদলিও না। বদলালে আবার আনইনস্টল করে ইনস্টল করতে হবে।
- keystore repo-তেই আছে, তাই repo Private রাখা ভালো।
- v1.8 প্রথমবার ইনস্টলের আগে পুরনো অ্যাপটা একবার আনইনস্টল করতে হবে (পুরনো সাইন আলাদা ছিল), Telegram লগইন আরেকবার করতে হবে। এরপর থেকে সব আপডেট ওপর দিয়ে ইনস্টল হবে।
