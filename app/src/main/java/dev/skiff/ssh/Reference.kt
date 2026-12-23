package dev.skiff.ssh

class Entry(val name: String, val zh: String, val en: String, val example: String)

private fun table(s: String) = s.trimIndent().lines().filter { it.isNotBlank() }.map { l -> l.split('|', limit = 4).let { Entry(it[0], it[1], it[2], it[3]) } }

val LINUX_COMMANDS by lazy { table("""
ls|列出目录内容|List directory contents|ls -lah /var/log
cd|切换目录|Change directory|cd /etc
pwd|显示当前目录|Print working directory|pwd
cp|复制文件或目录|Copy files|cp -a src/ dst/
mv|移动或重命名|Move or rename|mv old.txt new.txt
rm|删除文件（不可恢复）|Remove files (irreversible)|rm -i file.txt
mkdir|创建目录|Create directories|mkdir -p a/b/c
ln|创建链接|Create links|ln -s /opt/app current
find|按条件查找文件|Search for files|find / -name '*.log' -size +100M
grep|搜索文本|Search text|grep -rn 'error' /var/log
sed|流式编辑文本|Stream editor|sed -i 's/old/new/g' file
awk|按列处理文本|Column processing|awk '{print $1}' access.log
sort|排序|Sort lines|sort -nr counts.txt
uniq|合并相邻重复行|Collapse repeated lines|sort a | uniq -c
cut|截取列|Cut columns|cut -d: -f1 /etc/passwd
xargs|把输入变成参数|Build arguments from input|find . -name '*.tmp' -print0 | xargs -0 rm
cat|显示文件|Print files|cat /etc/os-release
less|分页查看|Page through a file|less +G /var/log/syslog
head|查看开头|Show the beginning|head -n 20 file
tail|查看或跟随结尾|Show or follow the end|tail -f /var/log/syslog
wc|统计行、词、字节|Count lines, words, bytes|wc -l file
diff|比较文件|Compare files|diff -u a.conf b.conf
tar|打包与解包|Archive files|tar czf backup.tgz /etc
zip|创建 zip|Create zip archives|zip -r out.zip dir
unzip|解压 zip|Extract zip archives|unzip out.zip -d dir
chmod|修改权限|Change permissions|chmod 644 file
chown|修改所有者|Change owner|chown -R www-data:www-data /var/www
stat|查看文件元数据|File metadata|stat -c '%a %U %n' file
df|磁盘空间|Disk space|df -hT
du|目录占用|Directory usage|du -xh --max-depth=1 / | sort -h
lsblk|列出块设备|List block devices|lsblk -f
mount|挂载文件系统|Mount a filesystem|mount /dev/vdb1 /data
fdisk|分区管理|Partition tables|fdisk -l
free|内存使用|Memory usage|free -h
top|实时进程|Live processes|top -o %MEM
ps|进程快照|Process snapshot|ps aux --sort=-%cpu | head
kill|向进程发信号|Signal a process|kill -TERM 1234
pkill|按名称发信号|Signal by name|pkill -HUP nginx
nice|调整优先级启动|Run with priority|nice -n 10 make
nohup|退出后继续运行|Survive logout|nohup ./job.sh > job.log 2>&1 &
uptime|运行时间与负载|Uptime and load|uptime
uname|系统信息|System information|uname -a
dmesg|内核日志|Kernel log|dmesg -T | tail
systemctl|管理服务|Manage services|systemctl status nginx
journalctl|查询系统日志|Query the journal|journalctl -u nginx -f
crontab|定时任务|Scheduled jobs|crontab -l
ssh|远程登录|Remote login|ssh -p 22 user@host
scp|远程复制|Remote copy|scp file user@host:/tmp/
rsync|增量同步|Incremental sync|rsync -avz src/ user@host:/dst/
curl|发起 HTTP 请求|HTTP requests|curl -I https://example.com
wget|下载文件|Download files|wget -c https://example.com/a.iso
ping|测试连通性|Test reachability|ping -c 4 1.1.1.1
traceroute|路由追踪|Trace the route|traceroute 1.1.1.1
mtr|持续路由追踪|Continuous trace|mtr -rwc 50 1.1.1.1
dig|查询 DNS|Query DNS|dig +short example.com
ip|网络接口与路由|Interfaces and routes|ip -br addr
ss|查看套接字|Inspect sockets|ss -tulpn
iptables|IPv4 防火墙|IPv4 firewall|iptables -L -n -v
nft|nftables 防火墙|nftables firewall|nft list ruleset
ufw|简易防火墙|Simple firewall|ufw status numbered
tcpdump|抓包|Capture packets|tcpdump -ni eth0 port 443
lsof|列出打开的文件|List open files|lsof -i :80
useradd|创建用户|Create a user|useradd -m -s /bin/bash alice
passwd|修改密码|Change password|passwd alice
usermod|修改用户|Modify a user|usermod -aG docker alice
sudo|以其他身份执行|Run as another user|sudo -u www-data id
apt|Debian/Ubuntu 软件包|Debian/Ubuntu packages|apt update && apt list --upgradable
dnf|Fedora/RHEL 软件包|Fedora/RHEL packages|dnf check-update
docker|容器管理|Containers|docker ps -a
tmux|终端复用|Terminal multiplexer|tmux new -As main
openssl|证书与加密工具|TLS toolkit|openssl x509 -in cert.pem -noout -dates
sha256sum|计算校验和|Checksums|sha256sum file.iso
date|显示或格式化时间|Show or format time|date '+%F %T'
timedatectl|时间与时区|Time and time zone|timedatectl set-timezone Asia/Shanghai
""") }

val C_FUNCTIONS by lazy { table("""
printf|格式化输出到 stdout <stdio.h>|Formatted output to stdout <stdio.h>|int printf(const char *format, ...);
snprintf|带长度限制的格式化 <stdio.h>|Bounded formatting <stdio.h>|int snprintf(char *s, size_t n, const char *format, ...);
scanf|格式化输入 <stdio.h>|Formatted input <stdio.h>|int scanf(const char *format, ...);
fopen|打开文件，失败返回 NULL <stdio.h>|Open a file, NULL on failure <stdio.h>|FILE *fopen(const char *path, const char *mode);
fclose|关闭文件 <stdio.h>|Close a file <stdio.h>|int fclose(FILE *stream);
fread|读取二进制块 <stdio.h>|Read blocks <stdio.h>|size_t fread(void *p, size_t size, size_t n, FILE *stream);
fwrite|写入二进制块 <stdio.h>|Write blocks <stdio.h>|size_t fwrite(const void *p, size_t size, size_t n, FILE *stream);
fgets|读取一行，保留换行符 <stdio.h>|Read a line, keeps newline <stdio.h>|char *fgets(char *s, int n, FILE *stream);
fseek|移动文件位置 <stdio.h>|Move file position <stdio.h>|int fseek(FILE *stream, long offset, int whence);
fflush|刷新输出缓冲 <stdio.h>|Flush output <stdio.h>|int fflush(FILE *stream);
perror|输出 errno 对应信息 <stdio.h>|Print errno message <stdio.h>|void perror(const char *s);
malloc|分配未初始化内存 <stdlib.h>|Allocate uninitialised memory <stdlib.h>|void *malloc(size_t size);
calloc|分配并清零 <stdlib.h>|Allocate zeroed memory <stdlib.h>|void *calloc(size_t n, size_t size);
realloc|调整大小，失败时原内存仍有效 <stdlib.h>|Resize; original stays valid on failure <stdlib.h>|void *realloc(void *p, size_t size);
free|释放内存 <stdlib.h>|Release memory <stdlib.h>|void free(void *p);
strtol|字符串转 long，可检错 <stdlib.h>|String to long with error checks <stdlib.h>|long strtol(const char *s, char **end, int base);
strtod|字符串转 double <stdlib.h>|String to double <stdlib.h>|double strtod(const char *s, char **end);
qsort|排序数组 <stdlib.h>|Sort an array <stdlib.h>|void qsort(void *base, size_t n, size_t size, int (*cmp)(const void *, const void *));
bsearch|在有序数组中二分查找 <stdlib.h>|Binary search <stdlib.h>|void *bsearch(const void *key, const void *base, size_t n, size_t size, int (*cmp)(const void *, const void *));
exit|正常终止程序 <stdlib.h>|Terminate normally <stdlib.h>|void exit(int status);
getenv|读取环境变量 <stdlib.h>|Read an environment variable <stdlib.h>|char *getenv(const char *name);
strlen|字符串长度，不含结尾 0 <string.h>|Length without terminator <string.h>|size_t strlen(const char *s);
strcmp|比较字符串 <string.h>|Compare strings <string.h>|int strcmp(const char *a, const char *b);
strncmp|比较前 n 个字符 <string.h>|Compare up to n chars <string.h>|int strncmp(const char *a, const char *b, size_t n);
strncpy|复制，可能没有结尾 0 <string.h>|Copy; may lack terminator <string.h>|char *strncpy(char *dst, const char *src, size_t n);
strchr|查找字符 <string.h>|Find a character <string.h>|char *strchr(const char *s, int c);
strstr|查找子串 <string.h>|Find a substring <string.h>|char *strstr(const char *s, const char *needle);
strtok|切分字符串，会修改原串 <string.h>|Tokenise; modifies input <string.h>|char *strtok(char *s, const char *delim);
memcpy|复制内存，区域不可重叠 <string.h>|Copy non-overlapping memory <string.h>|void *memcpy(void *dst, const void *src, size_t n);
memmove|复制内存，允许重叠 <string.h>|Copy, overlap allowed <string.h>|void *memmove(void *dst, const void *src, size_t n);
memset|填充内存 <string.h>|Fill memory <string.h>|void *memset(void *p, int c, size_t n);
memcmp|比较内存 <string.h>|Compare memory <string.h>|int memcmp(const void *a, const void *b, size_t n);
strerror|错误码转文字 <string.h>|Error code to text <string.h>|char *strerror(int errnum);
isalpha|是否字母，参数须为 unsigned char <ctype.h>|Is a letter; pass unsigned char <ctype.h>|int isalpha(int c);
isdigit|是否数字 <ctype.h>|Is a digit <ctype.h>|int isdigit(int c);
isspace|是否空白 <ctype.h>|Is whitespace <ctype.h>|int isspace(int c);
toupper|转大写 <ctype.h>|To upper case <ctype.h>|int toupper(int c);
sqrt|平方根 <math.h>|Square root <math.h>|double sqrt(double x);
pow|幂 <math.h>|Power <math.h>|double pow(double x, double y);
fabs|绝对值 <math.h>|Absolute value <math.h>|double fabs(double x);
floor|向下取整 <math.h>|Round down <math.h>|double floor(double x);
time|当前时间戳 <time.h>|Current time <time.h>|time_t time(time_t *t);
localtime|转为本地时间 <time.h>|To local time <time.h>|struct tm *localtime(const time_t *t);
strftime|格式化时间 <time.h>|Format time <time.h>|size_t strftime(char *s, size_t max, const char *format, const struct tm *tm);
clock|处理器时间 <time.h>|Processor time <time.h>|clock_t clock(void);
signal|设置信号处理 <signal.h>|Set a signal handler <signal.h>|void (*signal(int sig, void (*handler)(int)))(int);
assert|调试断言 <assert.h>|Debug assertion <assert.h>|void assert(scalar expression);
""") }
