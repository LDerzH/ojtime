#include <iostream>
using namespace std;

int main() {
    int year;
    cin >> year;

    // 能被 100 整除的年份，需要再判断能否被 400 整除。
    if (year % 400 == 0 || (year % 4 == 0 && year % 100 != 0)) {
        cout << 1;
    } else {
        cout << 0;
    }
    cout << '\n';
    return 0;
}
