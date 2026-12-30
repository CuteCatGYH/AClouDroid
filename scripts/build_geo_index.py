#!/usr/bin/env python3
"""
Builds the compact offline reverse-geocoding index at:
    app/src/main/assets/geo/world_geo.aclg

Data sources (public / open datasets cached under --raw-dir):
  1. Natural Earth 50m Admin-0 Countries (Public Domain)
  2. Aliyun DataV China Admin v3 Province & City boundaries
  3. GeoNames cities15000 (CC-BY 4.0)

Binary format ("ACLG", version 1, big-endian, gzip-compressed):
  - 4 bytes magic "ACLG"
  - uint16 version (1)
  - uint16 regionCount
    For each region:
      - uint8 kind (1=CN_SUB, 2=CN_PROV, 3=COUNTRY)
      - string displayName (uint16 len + UTF-8)
      - string searchText  (uint16 len + UTF-8)
      - string groupCode   (uint16 len + UTF-8)
      - int32 minLatE4, maxLatE4, minLonE4, maxLonE4
      - uint16 ringCount
        For each ring:
          - uint16 vertexCount
          - vertexCount * (int32 latE4, int32 lonE4)
  - uint16 placeCount
    For each place:
      - uint8 kind (1=CN_PLACE, 2=TW_PLACE, 3=WORLD_CITY)
      - string groupCode   (uint16 len + UTF-8)
      - int32 latE4, lonE4
      - string displayName (uint16 len + UTF-8)
      - string searchTokens (uint16 len + UTF-8)
"""

import argparse
import gzip
import json
import math
import os
import re
import struct
import urllib.request
import zipfile

CJK_RE = re.compile(r"[\u4e00-\u9fff]")

# Canonical short province names + English names for China's 34 provincial divisions
CN_PROV_META = {
    "110000": ("北京", "北京市", "Beijing"),
    "120000": ("天津", "天津市", "Tianjin"),
    "130000": ("河北", "河北省", "Hebei"),
    "140000": ("山西", "山西省", "Shanxi"),
    "150000": ("内蒙古", "内蒙古自治区", "Inner Mongolia Nei Mongol"),
    "210000": ("辽宁", "辽宁省", "Liaoning"),
    "220000": ("吉林", "吉林省", "Jilin"),
    "230000": ("黑龙江", "黑龙江省", "Heilongjiang"),
    "310000": ("上海", "上海市", "Shanghai"),
    "320000": ("江苏", "江苏省", "Jiangsu"),
    "330000": ("浙江", "浙江省", "Zhejiang"),
    "340000": ("安徽", "安徽省", "Anhui"),
    "350000": ("福建", "福建省", "Fujian"),
    "360000": ("江西", "江西省", "Jiangxi"),
    "370000": ("山东", "山东省", "Shandong"),
    "410000": ("河南", "河南省", "Henan"),
    "420000": ("湖北", "湖北省", "Hubei"),
    "430000": ("湖南", "湖南省", "Hunan"),
    "440000": ("广东", "广东省", "Guangdong"),
    "450000": ("广西", "广西壮族自治区", "Guangxi"),
    "460000": ("海南", "海南省", "Hainan"),
    "500000": ("重庆", "重庆市", "Chongqing"),
    "510000": ("四川", "四川省", "Sichuan"),
    "520000": ("贵州", "贵州省", "Guizhou"),
    "530000": ("云南", "云南省", "Yunnan"),
    "540000": ("西藏", "西藏自治区", "Tibet Xizang"),
    "610000": ("陕西", "陕西省", "Shaanxi"),
    "620000": ("甘肃", "甘肃省", "Gansu"),
    "630000": ("青海", "青海省", "Qinghai"),
    "640000": ("宁夏", "宁夏回族自治区", "Ningxia"),
    "650000": ("新疆", "新疆维吾尔自治区", "Xinjiang"),
    "710000": ("台湾", "台湾省", "Taiwan"),
    "810000": ("香港", "香港特别行政区", "Hong Kong"),
    "820000": ("澳门", "澳门特别行政区", "Macau Macao"),
}

MUNICIPALITIES = {"110000", "120000", "310000", "500000"}
SARS = {"810000", "820000"}

# Well-known autonomous prefecture / league short aliases for intuitive search
CN_CITY_ALIASES = {
    "伊犁哈萨克自治州": ("伊犁", "Yili Ili"),
    "巴音郭楞蒙古自治州": ("巴音郭楞", "巴州 库尔勒 Bayingol"),
    "博尔塔拉蒙古自治州": ("博尔塔拉", "博州 Bortala"),
    "克孜勒苏柯尔克孜自治州": ("克孜勒苏", "克州 Kizilsu"),
    "昌吉回族自治州": ("昌吉", "Changji"),
    "乌鲁木齐市": ("乌鲁木齐", "Urumqi Wulumuqi"),
    "喀什地区": ("喀什", "Kashgar Kashi"),
    "阿勒泰地区": ("阿勒泰", "Altay Aletai"),
    "吐鲁番市": ("吐鲁番", "Turpan Tulufan"),
    "哈密市": ("哈密", "Hami"),
    "阿克苏地区": ("阿克苏", "Aksu"),
    "和田地区": ("和田", "Hotan Hetian"),
    "塔城地区": ("塔城", "Tacheng"),
    "克拉玛依市": ("克拉玛依", "Karamay"),
    "大理白族自治州": ("大理", "Dali"),
    "西双版纳傣族自治州": ("西双版纳", "版纳 Xishuangbanna"),
    "迪庆藏族自治州": ("迪庆", "香格里拉 Diqing Shangri-La"),
    "丽江市": ("丽江", "Lijiang"),
    "怒江傈僳族自治州": ("怒江", "Nujiang"),
    "德宏傣族景颇族自治州": ("德宏", "Dehong"),
    "红河哈尼族彝族自治州": ("红河", "Honghe"),
    "文山壮族苗族自治州": ("文山", "Wenshan"),
    "楚雄彝族自治州": ("楚雄", "Chuxiong"),
    "阿坝藏族羌族自治州": ("阿坝", "九寨沟 Aba Ngawa"),
    "甘孜藏族自治州": ("甘孜", "稻城 康定 Ganzi Garze"),
    "凉山彝族自治州": ("凉山", "西昌 Liangshan"),
    "延边朝鲜族自治州": ("延边", "延吉 Yanbian"),
    "恩施土家族苗族自治州": ("恩施", "Enshi"),
    "湘西土家族苗族自治州": ("湘西", "凤凰 Xiangxi"),
    "黔东南苗族侗族自治州": ("黔东南", "凯里 Qiandongnan"),
    "黔南布依族苗族自治州": ("黔南", "Qiannan"),
    "黔西南布依族苗族自治州": ("黔西南", "Qianxinan"),
    "海西蒙古族藏族自治州": ("海西", "格尔木 Haixi"),
    "海南藏族自治州": ("海南州", "青海湖 Hainan"),
    "海北藏族自治州": ("海北", "Haibei"),
    "玉树藏族自治州": ("玉树", "Yushu"),
    "果洛藏族自治州": ("果洛", "Golog"),
    "黄南藏族自治州": ("黄南", "Huangnan"),
    "临夏回族自治州": ("临夏", "Linxia"),
    "甘南藏族自治州": ("甘南", "Gannan"),
    "呼伦贝尔市": ("呼伦贝尔", "海拉尔 Hulunbuir"),
    "锡林郭勒盟": ("锡林郭勒", "Xilingol"),
    "阿拉善盟": ("阿拉善", "Alxa"),
    "兴安盟": ("兴安盟", "Hinggan"),
    "拉萨市": ("拉萨", "Lhasa"),
    "林芝市": ("林芝", "Nyingchi"),
    "日喀则市": ("日喀则", "Shigatse"),
    "山南市": ("山南", "Shannan"),
    "昌都市": ("昌都", "Chamdo"),
    "那曲市": ("那曲", "Nagqu"),
    "阿里地区": ("阿里", "Ngari"),
}

# Preferred simplified Chinese names for popular overseas cities when GeoNames alternates mix Trad/Simp
PREFERRED_CITY_ZH = {
    ("JP", "Tokyo"): ("东京", "東京 东京都 Tokyo"),
    ("JP", "Osaka"): ("大阪", "大阪市 Osaka"),
    ("JP", "Kyoto"): ("京都", "京都市 Kyoto"),
    ("JP", "Sapporo"): ("札幌", "北海道 札幌 Sapporo Hokkaido"),
    ("JP", "Yokohama"): ("横滨", "橫濱 Yokohama"),
    ("JP", "Nagoya"): ("名古屋", "Nagoya"),
    ("JP", "Fukuoka"): ("福冈", "福岡 Fukuoka"),
    ("JP", "Kobe"): ("神户", "神戶 Kobe"),
    ("JP", "Nara"): ("奈良", "Nara"),
    ("JP", "Naha"): ("冲绳", "那霸 冲绳 沖繩 Okinawa Naha"),
    ("JP", "Hakodate"): ("函馆", "函館 北海道 Hakodate"),
    ("JP", "Sendai"): ("仙台", "Sendai"),
    ("JP", "Hiroshima"): ("广岛", "廣島 Hiroshima"),
    ("JP", "Kamakura"): ("镰仓", "鎌倉 Kamakura"),
    ("KR", "Seoul"): ("首尔", "首爾 汉城 Seoul"),
    ("KR", "Busan"): ("釜山", "Busan"),
    ("KR", "Jeju City"): ("济州", "濟州 济州岛 Jeju"),
    ("KR", "Incheon"): ("仁川", "Incheon"),
    ("TH", "Bangkok"): ("曼谷", "Bangkok"),
    ("TH", "Chiang Mai"): ("清迈", "清邁 Chiang Mai"),
    ("TH", "Phuket"): ("普吉", "普吉岛 普吉島 Phuket"),
    ("TH", "Pattaya"): ("芭堤雅", "芭提雅 Pattaya"),
    ("SG", "Singapore"): ("新加坡", "Singapore"),
    ("MY", "Kuala Lumpur"): ("吉隆坡", "Kuala Lumpur"),
    ("MY", "George Town"): ("槟城", "檳城 乔治市 Penang"),
    ("MY", "Kota Kinabalu"): ("亚庇", "沙巴 亞庇 Kota Kinabalu Sabah"),
    ("ID", "Denpasar"): ("巴厘岛", "峇里島 登巴萨 Bali Denpasar"),
    ("ID", "Jakarta"): ("雅加达", "雅加達 Jakarta"),
    ("VN", "Hanoi"): ("河内", "河內 Hanoi"),
    ("VN", "Ho Chi Minh City"): ("胡志明市", "西贡 胡志明 Ho Chi Minh Saigon"),
    ("VN", "Da Nang"): ("岘港", "峴港 Da Nang"),
    ("VN", "Nha Trang"): ("芽庄", "芽莊 Nha Trang"),
    ("US", "New York City"): ("纽约", "紐約 New York NYC"),
    ("US", "Los Angeles"): ("洛杉矶", "洛杉磯 加州 Los Angeles California LA"),
    ("US", "San Francisco"): ("旧金山", "三藩市 舊金山 加州 San Francisco SF"),
    ("US", "Seattle"): ("西雅图", "西雅圖 Seattle"),
    ("US", "Chicago"): ("芝加哥", "Chicago"),
    ("US", "Boston"): ("波士顿", "波士頓 Boston"),
    ("US", "Washington, D.C."): ("华盛顿", "華盛頓 Washington DC"),
    ("US", "Las Vegas"): ("拉斯维加斯", "拉斯維加斯 Las Vegas"),
    ("US", "Miami"): ("迈阿密", "邁阿密 Miami"),
    ("US", "Honolulu"): ("檀香山", "夏威夷 火奴鲁鲁 Honolulu Hawaii"),
    ("US", "San Jose"): ("圣何塞", "硅谷 聖荷西 San Jose"),
    ("US", "San Diego"): ("圣迭戈", "圣地亚哥 San Diego"),
    ("GB", "London"): ("伦敦", "倫敦 London"),
    ("GB", "Edinburgh"): ("爱丁堡", "愛丁堡 Edinburgh"),
    ("GB", "Manchester"): ("曼彻斯特", "曼徹斯特 Manchester"),
    ("GB", "Oxford"): ("牛津", "Oxford"),
    ("GB", "Cambridge"): ("剑桥", "劍橋 Cambridge"),
    ("FR", "Paris"): ("巴黎", "Paris"),
    ("FR", "Nice"): ("尼斯", "Nice"),
    ("FR", "Lyon"): ("里昂", "Lyon"),
    ("FR", "Marseille"): ("马赛", "馬賽 Marseille"),
    ("DE", "Berlin"): ("柏林", "Berlin"),
    ("DE", "Munich"): ("慕尼黑", "Munich München"),
    ("DE", "Frankfurt am Main"): ("法兰克福", "法蘭克福 Frankfurt"),
    ("IT", "Rome"): ("罗马", "羅馬 Rome Roma"),
    ("IT", "Milan"): ("米兰", "米蘭 Milan Milano"),
    ("IT", "Venice"): ("威尼斯", "Venice Venezia"),
    ("IT", "Florence"): ("佛罗伦萨", "佛羅倫斯 Florence Firenze"),
    ("ES", "Madrid"): ("马德里", "馬德里 Madrid"),
    ("ES", "Barcelona"): ("巴塞罗那", "巴塞隆納 Barcelona"),
    ("CH", "Zurich"): ("苏黎世", "蘇黎世 Zurich Zürich"),
    ("CH", "Geneva"): ("日内瓦", "日內瓦 Geneva"),
    ("NL", "Amsterdam"): ("阿姆斯特丹", "Amsterdam"),
    ("AT", "Vienna"): ("维也纳", "維也納 Vienna Wien"),
    ("CZ", "Prague"): ("布拉格", "Prague Praha"),
    ("AU", "Sydney"): ("悉尼", "雪梨 Sydney"),
    ("AU", "Melbourne"): ("墨尔本", "墨爾本 Melbourne"),
    ("AU", "Brisbane"): ("布里斯班", "布里斯本 Brisbane"),
    ("AU", "Perth"): ("珀斯", "Perth"),
    ("NZ", "Auckland"): ("奥克兰", "奧克蘭 Auckland"),
    ("NZ", "Queenstown"): ("皇后镇", "皇后鎮 Queenstown"),
    ("CA", "Vancouver"): ("温哥华", "溫哥華 Vancouver"),
    ("CA", "Toronto"): ("多伦多", "多倫多 Toronto"),
    ("CA", "Montréal"): ("蒙特利尔", "蒙特婁 Montreal"),
    ("RU", "Moscow"): ("莫斯科", "Moscow"),
    ("RU", "Saint Petersburg"): ("圣彼得堡", "聖彼得堡 Saint Petersburg"),
    ("AE", "Dubai"): ("迪拜", "杜拜 Dubai"),
    ("AE", "Abu Dhabi"): ("阿布扎比", "Abu Dhabi"),
    ("TR", "Istanbul"): ("伊斯坦布尔", "伊斯坦堡 Istanbul"),
    ("EG", "Cairo"): ("开罗", "開羅 Cairo"),
    ("GR", "Athens"): ("雅典", "Athens"),
    ("PT", "Lisbon"): ("里斯本", "Lisbon"),
    ("SE", "Stockholm"): ("斯德哥尔摩", "Stockholm"),
    ("NO", "Oslo"): ("奥斯陆", "奧斯陸 Oslo"),
    ("DK", "Copenhagen"): ("哥本哈根", "Copenhagen"),
    ("FI", "Helsinki"): ("赫尔辛基", "Helsinki"),
    ("IS", "Reykjavík"): ("雷克雅未克", "Reykjavik"),
}

COUNTRY_ZH_OVERRIDES = {
    "US": ("美国", "美利坚合众国 美國 United States USA America"),
    "GB": ("英国", "英國 大不列颠 United Kingdom UK Britain England"),
    "JP": ("日本", "日本国 Japan"),
    "KR": ("韩国", "韓國 南韩 South Korea Korea"),
    "KP": ("朝鲜", "朝鮮 北韩 North Korea"),
    "FR": ("法国", "法國 France"),
    "DE": ("德国", "德國 Germany Deutschland"),
    "IT": ("意大利", "義大利 Italy"),
    "ES": ("西班牙", "Spain"),
    "CH": ("瑞士", "Switzerland"),
    "NL": ("荷兰", "荷蘭 Netherlands Holland"),
    "AT": ("奥地利", "奧地利 Austria"),
    "AU": ("澳大利亚", "澳洲 澳大利亞 Australia"),
    "NZ": ("新西兰", "紐西蘭 新西蘭 New Zealand"),
    "CA": ("加拿大", "Canada"),
    "SG": ("新加坡", "Singapore"),
    "TH": ("泰国", "泰國 Thailand"),
    "MY": ("马来西亚", "馬來西亞 大马 Malaysia"),
    "ID": ("印度尼西亚", "印尼 印度尼西亞 Indonesia"),
    "VN": ("越南", "Vietnam"),
    "PH": ("菲律宾", "菲律賓 Philippines"),
    "RU": ("俄罗斯", "俄羅斯 俄国 Russia"),
    "AE": ("阿联酋", "阿拉伯联合酋长国 阿聯酋 UAE United Arab Emirates"),
    "TR": ("土耳其", "Turkey Türkiye"),
    "EG": ("埃及", "Egypt"),
    "GR": ("希腊", "希臘 Greece"),
    "PT": ("葡萄牙", "Portugal"),
    "SE": ("瑞典", "Sweden"),
    "NO": ("挪威", "Norway"),
    "DK": ("丹麦", "丹麥 Denmark"),
    "FI": ("芬兰", "芬蘭 Finland"),
    "IS": ("冰岛", "冰島 Iceland"),
    "CZ": ("捷克", "Czechia Czech Republic"),
    "HU": ("匈牙利", "Hungary"),
    "PL": ("波兰", "波蘭 Poland"),
    "BE": ("比利时", "比利時 Belgium"),
    "IE": ("爱尔兰", "愛爾蘭 Ireland"),
    "IN": ("印度", "India"),
    "BR": ("巴西", "Brazil"),
    "MX": ("墨西哥", "Mexico"),
    "AR": ("阿根廷", "Argentina"),
    "ZA": ("南非", "South Africa"),
    "MA": ("摩洛哥", "Morocco"),
    "KH": ("柬埔寨", "Cambodia"),
    "LA": ("老挝", "寮國 老撾 Laos"),
    "MM": ("缅甸", "緬甸 Myanmar"),
    "NP": ("尼泊尔", "尼泊爾 Nepal"),
    "LK": ("斯里兰卡", "斯里蘭卡 Sri Lanka"),
    "MV": ("马尔代夫", "馬爾地夫 馬爾代夫 Maldives"),
    "KZ": ("哈萨克斯坦", "哈薩克斯坦 Kazakhstan"),
    "MN": ("蒙古", "蒙古国 Mongolia"),
}

TW_CITIES = [
    ("台北", "台北市 臺北 臺北市 Taipei", 25.0330, 121.5654),
    ("新北", "新北市 New Taipei", 25.0120, 121.4657),
    ("基隆", "基隆市 Keelung", 25.1276, 121.7392),
    ("桃园", "桃园市 桃園 Taoyuan", 24.9936, 121.3010),
    ("新竹", "新竹市 新竹县 Hsinchu", 24.8138, 120.9675),
    ("苗栗", "苗栗县 Miaoli", 24.5602, 120.8214),
    ("台中", "台中市 臺中 臺中市 Taichung", 24.1477, 120.6736),
    ("彰化", "彰化县 Changhua", 24.0518, 120.5161),
    ("南投", "南投县 日月潭 Nantou", 23.9609, 120.9719),
    ("云林", "云林县 雲林 Yunlin", 23.7092, 120.4313),
    ("嘉义", "嘉义市 嘉义县 嘉義 阿里山 Chiayi", 23.4801, 120.4491),
    ("台南", "台南市 臺南 臺南市 Tainan", 22.9999, 120.2269),
    ("高雄", "高雄市 Kaohsiung", 22.6273, 120.3014),
    ("屏东", "屏东县 屏東 垦丁 墾丁 Pingtung Kenting", 22.6714, 120.4880),
    ("宜兰", "宜兰县 宜蘭 Yilan", 24.7570, 121.7530),
    ("花莲", "花莲县 花蓮 Hualien", 23.9872, 121.6016),
    ("台东", "台东县 臺東 Taitung", 22.7583, 121.1444),
    ("澎湖", "澎湖县 Penghu", 23.5712, 119.5793),
    ("金门", "金门县 金門 Kinmen", 24.4493, 118.3767),
]


# Famous county/district aliases (e.g. Huangdao <-> West Coast New Area, Burqin <-> Kanas)
CN_DISTRICT_ALIASES = {
    "黄岛区": "西海岸 西海岸新区 青岛西海岸 胶南",
    "布尔津县": "喀纳斯 禾木",
    "新源县": "那拉提",
    "特克斯县": "八卦城 喀拉峻",
    "昭苏县": "夏塔",
    "霍城县": "赛里木湖 薰衣草",
    "博乐市": "赛里木湖",
    "温泉县": "赛里木湖",
    "若羌县": "罗布泊",
    "九寨沟县": "九寨沟",
    "稻城县": "稻城亚丁 亚丁",
    "香格里拉市": "香格里拉 独克宗",
    "桐庐县": "桐庐",
    "淳安县": "千岛湖",
    "婺源县": "婺源",
    "凤凰县": "凤凰古城",
    "阳朔县": "阳朔",
    "平潭县": "平潭 平潭岛",
    "长岛县": "长岛",
    "蓬莱区": "蓬莱 长岛",
    "崂山区": "崂山",
    "浦东新区": "浦东 陆家嘴 迪士尼",
    "滨海新区": "滨海 塘沽",
}


def short_cn_district(name: str) -> str:
    for suffix in ("特别行政区", "自治县", "自治旗", "林区", "特区", "新区", "矿区", "市", "区", "县", "旗"):
        if name.endswith(suffix) and len(name) > len(suffix) + 1:
            return name[: -len(suffix)]
    return name


def short_cn_city(name: str) -> str:
    if name in CN_CITY_ALIASES:
        return CN_CITY_ALIASES[name][0]
    for suffix in ("特别行政区", "林区", "新区", "地区", "自治州", "自治县", "自治旗", "市", "盟", "区", "县"):
        if name.endswith(suffix) and len(name) > len(suffix) + 1:
            return name[: -len(suffix)]
    if name.endswith("市") and len(name) >= 3:
        return name[:-1]
    return name


def perp_dist(pt, a, b):
    x, y = pt
    x1, y1 = a
    x2, y2 = b
    dx, dy = x2 - x1, y2 - y1
    if dx == 0 and dy == 0:
        return math.hypot(x - x1, y - y1)
    t = max(0.0, min(1.0, ((x - x1) * dx + (y - y1) * dy) / (dx * dx + dy * dy)))
    return math.hypot(x - (x1 + t * dx), y - (y1 + t * dy))


def rdp(points, eps):
    if len(points) <= 3:
        return points
    # Iterative Douglas-Peucker to avoid recursion depth issues
    keep = [False] * len(points)
    keep[0] = True
    keep[-1] = True
    stack = [(0, len(points) - 1)]
    while stack:
        s, e = stack.pop()
        if e - s <= 1:
            continue
        max_d = -1.0
        idx = s
        a, b = points[s], points[e]
        for i in range(s + 1, e):
            d = perp_dist(points[i], a, b)
            if d > max_d:
                max_d = d
                idx = i
        if max_d > eps:
            keep[idx] = True
            stack.append((s, idx))
            stack.append((idx, e))
    return [p for p, k in zip(points, keep) if k]


def polygon_area_approx(ring):
    area = 0.0
    n = len(ring)
    for i in range(n - 1):
        area += ring[i][0] * ring[i + 1][1] - ring[i + 1][0] * ring[i][1]
    return abs(area) * 0.5


def extract_rings(geom, eps, min_area):
    if not geom:
        return []
    gtype = geom.get("type")
    coords = geom.get("coordinates") or []
    raw_rings = []
    if gtype == "Polygon":
        if coords:
            raw_rings.append(coords[0])
    elif gtype == "MultiPolygon":
        for poly in coords:
            if poly:
                raw_rings.append(poly[0])

    # Sort rings largest first, always keep the largest ring of each feature
    scored = []
    for r in raw_rings:
        if len(r) < 3:
            continue
        area = polygon_area_approx(r)
        scored.append((area, r))
    scored.sort(key=lambda x: x[0], reverse=True)

    out_rings = []
    for idx, (area, r) in enumerate(scored):
        if idx > 0 and area < min_area:
            continue
        # Ensure closed ring before simplification, then strip duplicate closing vertex
        pts = [(float(p[0]), float(p[1])) for p in r]
        if pts[0] == pts[-1] and len(pts) > 3:
            pts = pts[:-1]
        if len(pts) < 3:
            continue
        # Simplify closed loop by splitting at farthest point from pts[0]
        if len(pts) > 6 and eps > 0:
            far_i = max(range(1, len(pts)), key=lambda i: (pts[i][0] - pts[0][0]) ** 2 + (pts[i][1] - pts[0][1]) ** 2)
            part1 = rdp(pts[: far_i + 1], eps)
            part2 = rdp(pts[far_i:] + [pts[0]], eps)
            simp = part1[:-1] + part2[:-1]
        else:
            simp = pts
        if len(simp) >= 3:
            # Store as (lat, lon)
            out_rings.append([(lat, lon) for lon, lat in simp])
    return out_rings


def bbox_of_rings(rings):
    min_lat = min(lat for r in rings for lat, _ in r)
    max_lat = max(lat for r in rings for lat, _ in r)
    min_lon = min(lon for r in rings for _, lon in r)
    max_lon = max(lon for r in rings for _, lon in r)
    return min_lat, max_lat, min_lon, max_lon


def point_in_ring(lat, lon, ring):
    inside = False
    n = len(ring)
    j = n - 1
    for i in range(n):
        yi, xi = ring[i]
        yj, xj = ring[j]
        if ((yi > lat) != (yj > lat)) and (lon < (xj - xi) * (lat - yi) / (yj - yi + 1e-12) + xi):
            inside = not inside
        j = i
    return inside


def uniq_tokens(*parts):
    seen = set()
    out = []
    for p in parts:
        if not p:
            continue
        for tok in str(p).split():
            k = tok.lower()
            if k not in seen:
                seen.add(k)
                out.append(tok)
    return " ".join(out)


def write_str(buf: bytearray, s: str):
    b = s.encode("utf-8")
    buf.extend(struct.pack(">H", len(b)))
    buf.extend(b)


def e4(v: float) -> int:
    return int(round(v * 10000.0))


def build_index(raw_dir: str, out_path: str):
    regions = []  # (kind, displayName, searchText, groupCode, bbox, rings)
    places = []   # (kind, groupCode, lat, lon, displayName, searchTokens)

    # 1. China provinces + county/district-level boundaries from Aliyun DataV
    cn_provs = json.load(open(os.path.join(raw_dir, "cn_provinces.json")))
    prov_full_dir = os.path.join(raw_dir, "cn_prov_full")
    city_full_dir = os.path.join(raw_dir, "cn_city_full")

    cn_district_count = 0

    for pf in cn_provs["features"]:
        props = pf["properties"]
        adcode = str(props.get("adcode") or "")
        if adcode not in CN_PROV_META:
            continue
        prov_short, prov_full, prov_en = CN_PROV_META[adcode]

        if adcode in SARS:
            rings = extract_rings(pf["geometry"], eps=0.008, min_area=0.0005)
            if not rings:
                continue
            bbox = bbox_of_rings(rings)
            search = uniq_tokens("中国", prov_full, prov_short, "China", prov_en)
            regions.append((1, prov_short, search, adcode, bbox, rings))
            center = props.get("center") or props.get("centroid")
            if center and len(center) == 2:
                places.append((1, adcode, float(center[1]), float(center[0]), prov_short, search))
            cn_district_count += 1
            continue

        if adcode == "710000":
            rings = extract_rings(pf["geometry"], eps=0.025, min_area=0.005)
            if rings:
                bbox = bbox_of_rings(rings)
                search = uniq_tokens("中国", prov_full, prov_short, "台灣 臺灣 China", prov_en)
                regions.append((2, prov_short, search, adcode, bbox, rings))
            for disp, toks, lat, lon in TW_CITIES:
                places.append((2, "710000", lat, lon, disp, uniq_tokens(disp, toks)))
            continue

        sub_path = os.path.join(prov_full_dir, f"{adcode}_full.json")
        if not os.path.exists(sub_path):
            continue
        sub_doc = json.load(open(sub_path))

        if adcode in MUNICIPALITIES:
            # Direct-administered municipalities: features in prov_full are already districts/counties.
            for sf in sub_doc.get("features", []):
                sprops = sf.get("properties") or {}
                dname = str(sprops.get("name") or "").strip()
                dadcode = str(sprops.get("adcode") or "")
                if not dname:
                    continue
                rings = extract_rings(sf.get("geometry"), eps=0.012, min_area=0.001)
                if not rings:
                    continue
                bbox = bbox_of_rings(rings)
                dshort = short_cn_district(dname)
                dalias = CN_DISTRICT_ALIASES.get(dname, "")
                display = f"{prov_short} · {dname}"
                search = uniq_tokens(
                    "中国", prov_full, prov_short, dname, dshort, dalias, "China", prov_en
                )
                gcode = dadcode or adcode
                regions.append((1, display, search, gcode, bbox, rings))
                center = sprops.get("center") or sprops.get("centroid")
                if center and len(center) == 2:
                    places.append((1, gcode, float(center[1]), float(center[0]), dname, uniq_tokens(dname, dshort, dalias)))
                cn_district_count += 1
            continue

        # Ordinary provinces / autonomous regions: descend into county/district polygons when available.
        for sf in sub_doc.get("features", []):
            sprops = sf.get("properties") or {}
            cname = str(sprops.get("name") or "").strip()
            sadcode = str(sprops.get("adcode") or "")
            if not cname:
                continue
            cshort = short_cn_city(cname)
            calias = CN_CITY_ALIASES[cname][1] if cname in CN_CITY_ALIASES else ""

            city_sub_path = os.path.join(city_full_dir, f"{sadcode}_full.json") if sadcode else ""
            district_feats = []
            if city_sub_path and os.path.exists(city_sub_path):
                district_feats = json.load(open(city_sub_path)).get("features") or []

            if district_feats:
                for df in district_feats:
                    dprops = df.get("properties") or {}
                    dname = str(dprops.get("name") or "").strip()
                    dadcode = str(dprops.get("adcode") or "")
                    if not dname:
                        continue
                    rings = extract_rings(df.get("geometry"), eps=0.014, min_area=0.0015)
                    if not rings:
                        continue
                    bbox = bbox_of_rings(rings)
                    dshort = short_cn_district(dname)
                    dalias = CN_DISTRICT_ALIASES.get(dname, "")
                    # Avoid redundant "吐鲁番 · 吐鲁番" if district equals city short name
                    display = f"{prov_short} · {cshort} · {dname}" if dname != cshort else f"{prov_short} · {cshort}"
                    search = uniq_tokens(
                        "中国", prov_full, prov_short, cname, cshort, calias,
                        dname, dshort, dalias, "China", prov_en
                    )
                    gcode = dadcode or sadcode or adcode
                    regions.append((1, display, search, gcode, bbox, rings))
                    center = dprops.get("center") or dprops.get("centroid")
                    if center and len(center) == 2:
                        places.append((1, gcode, float(center[1]), float(center[0]), dname, uniq_tokens(dname, dshort, dalias)))
                    cn_district_count += 1
            else:
                # Province-administered county-level city / forestry district (e.g. Dongguan, Zhongshan, Shihezi)
                rings = extract_rings(sf.get("geometry"), eps=0.016, min_area=0.002)
                if not rings:
                    continue
                bbox = bbox_of_rings(rings)
                dalias = CN_DISTRICT_ALIASES.get(cname, "")
                display = f"{prov_short} · {cname}" if cname.endswith(("县", "林区")) else f"{prov_short} · {cshort}"
                search = uniq_tokens(
                    "中国", prov_full, prov_short, cname, cshort, calias, dalias, "China", prov_en
                )
                gcode = sadcode or adcode
                regions.append((1, display, search, gcode, bbox, rings))
                center = sprops.get("center") or sprops.get("centroid")
                if center and len(center) == 2:
                    places.append((1, gcode, float(center[1]), float(center[0]), cshort, uniq_tokens(cname, cshort, dalias)))
                cn_district_count += 1

    # 2. Global countries (excluding CN/HK/MO/TW already covered at higher fidelity above)
    ne = json.load(open(os.path.join(raw_dir, "ne_countries.geojson")))
    country_iso_set = set()
    for feat in ne["features"]:
        p = feat.get("properties") or {}
        iso = p.get("ISO_A2")
        if not iso or iso == "-99":
            iso = p.get("ISO_A2_EH") or ""
        iso = str(iso).strip().upper()
        if not iso or iso in ("-99", "CN", "HK", "MO", "TW", "AQ"):
            continue
        rings = extract_rings(feat.get("geometry"), eps=0.06, min_area=0.04)
        if not rings:
            continue
        bbox = bbox_of_rings(rings)
        name_en = str(p.get("NAME_EN") or p.get("NAME") or "").strip()
        name_zh = str(p.get("NAME_ZH") or "").strip()
        name_zht = str(p.get("NAME_ZHT") or "").strip()
        if iso in COUNTRY_ZH_OVERRIDES:
            disp_zh, extra = COUNTRY_ZH_OVERRIDES[iso]
            display = disp_zh
            search = uniq_tokens(disp_zh, name_zh, name_zht, name_en, extra)
        else:
            display = name_zh if name_zh else name_en
            search = uniq_tokens(name_zh, name_zht, name_en)
        regions.append((3, display, search, iso, bbox, rings))
        country_iso_set.add(iso)

    # 3. GeoNames cities15000 (overseas cities only; China is already covered at full county/district polygon level above)
    zf = zipfile.ZipFile(os.path.join(raw_dir, "cities15000.zip"))
    abroad_by_cc = {}

    for raw_line in zf.open("cities15000.txt"):
        cols = raw_line.decode("utf-8").rstrip("\n").split("\t")
        if len(cols) < 15:
            continue
        name = cols[1].strip()
        ascii_name = cols[2].strip()
        alts = [a.strip() for a in cols[3].split(",") if a.strip()] if cols[3] else []
        lat = float(cols[4])
        lon = float(cols[5])
        fcode = cols[7].strip()
        cc = cols[8].strip().upper()
        pop = int(cols[14] or 0)

        if cc not in country_iso_set:
            continue
        # Skip sub-city neighborhoods / districts (PPLX) so metro centers like New York / Tokyo / London aren't shadowed.
        if fcode == "PPLX":
            continue
        zh_alts = [a for a in alts if CJK_RE.search(a) and len(a) <= 12]
        abroad_by_cc.setdefault(cc, []).append((pop, fcode, name, ascii_name, zh_alts, lat, lon))

    # Select overseas cities: curated + capitals + large cities, balanced across countries
    abroad_count = 0
    for cc, rows in abroad_by_cc.items():
        rows.sort(key=lambda x: (1 if (cc, x[2]) in PREFERRED_CITY_ZH else 0, 1 if x[1] == "PPLC" else 0, x[0]), reverse=True)
        picked = 0
        seen_names = set()
        picked_coords = []
        for pop, fcode, name, ascii_name, zh_alts, lat, lon in rows:
            is_curated = (cc, name) in PREFERRED_CITY_ZH
            is_capital = fcode in ("PPLC", "PPLA")
            if not is_curated:
                if picked >= 45:
                    break
                if picked >= 15 and pop < 150000 and not is_capital:
                    continue
                if picked >= 5 and pop < 40000 and not is_capital:
                    continue
                # Avoid metro-area boroughs / suburbs (e.g. Brooklyn/Manhattan/Jersey City) shadowing a larger picked metro center.
                too_close = False
                for plat, plon in picked_coords:
                    if abs(lat - plat) < 0.35 and abs(lon - plon) < 0.45:
                        dlat = math.radians(lat - plat)
                        dlon = math.radians(lon - plon)
                        a = math.sin(dlat / 2) ** 2 + math.cos(math.radians(lat)) * math.cos(math.radians(plat)) * math.sin(dlon / 2) ** 2
                        if 2 * 6371.0 * math.asin(min(1.0, math.sqrt(a))) < 30.0:
                            too_close = True
                            break
                if too_close:
                    continue
            if is_curated:
                disp, extra = PREFERRED_CITY_ZH[(cc, name)]
                toks = uniq_tokens(disp, extra, name, ascii_name)
            else:
                # Pick cleanest Chinese alternate if available, else English name
                clean_zh = [z for z in zh_alts if not any(ch in z for ch in ("(", ")", " ", "·")) and len(z) <= 8]
                disp = clean_zh[-1] if clean_zh else name
                toks = uniq_tokens(disp, " ".join(clean_zh[:2]), name, ascii_name)
            nk = disp.lower()
            if nk in seen_names:
                continue
            seen_names.add(nk)
            places.append((3, cc, lat, lon, disp, toks))
            picked_coords.append((lat, lon))
            picked += 1
            abroad_count += 1

    # Serialize binary payload
    buf = bytearray()
    buf.extend(b"ACLG")
    buf.extend(struct.pack(">H", 1))
    buf.extend(struct.pack(">H", len(regions)))

    total_verts = 0
    for kind, disp, search, gcode, (min_la, max_la, min_lo, max_lo), rings in regions:
        buf.extend(struct.pack(">B", kind))
        write_str(buf, disp)
        write_str(buf, search)
        write_str(buf, gcode)
        buf.extend(struct.pack(">iiii", e4(min_la), e4(max_la), e4(min_lo), e4(max_lo)))
        buf.extend(struct.pack(">H", len(rings)))
        for ring in rings:
            buf.extend(struct.pack(">H", len(ring)))
            for lat, lon in ring:
                buf.extend(struct.pack(">ii", e4(lat), e4(lon)))
            total_verts += len(ring)

    buf.extend(struct.pack(">H", len(places)))
    for kind, gcode, lat, lon, disp, toks in places:
        buf.extend(struct.pack(">B", kind))
        write_str(buf, gcode)
        buf.extend(struct.pack(">ii", e4(lat), e4(lon)))
        write_str(buf, disp)
        write_str(buf, toks)

    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    compressed = gzip.compress(bytes(buf), compresslevel=9)
    with open(out_path, "wb") as f:
        f.write(compressed)

    print(
        f"Built {out_path}: regions={len(regions)} (cn_districts={cn_district_count}), verts={total_verts}, "
        f"places={len(places)} (tw={len(TW_CITIES)}, abroad={abroad_count}), "
        f"raw={len(buf)/1024:.1f} KB, gz={len(compressed)/1024:.1f} KB"
    )


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--raw-dir",
        default="scripts/geo_raw",
        help="Directory containing Natural Earth (ne_countries.geojson), GeoNames (cities15000.zip), and China admin GeoJSON files.",
    )
    parser.add_argument(
        "--out",
        default="app/src/main/assets/geo/world_geo.aclg",
    )
    args = parser.parse_args()
    build_index(args.raw_dir, args.out)


if __name__ == "__main__":
    main()
