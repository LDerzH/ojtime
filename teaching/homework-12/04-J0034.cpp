#include <iostream>
using namespace std;

int main() {
    int a, b, c;
    cin >> a >> b >> c;

    // 如果一对相邻的数顺序反了，就用临时变量交换。
    if (a > b) {
        int temp = a;
        a = b;
        b = temp;
    }
    // 这一步把最大的数放到 c。
    if (b > c) {
        int temp = b;
        b = c;
        c = temp;
    }
    // 最后把前面两个数排好。
    if (a > b) {
        int temp = a;
        a = b;
        b = temp;
    }
    cout << a << ' ' << b << ' ' << c;
    cout << '\n';
    return 0;
}
