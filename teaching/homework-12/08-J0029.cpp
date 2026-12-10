#include <iostream>
using namespace std;

int main() {
    int x;
    cin >> x;

    bool isEven = (x % 2 == 0);
    bool inRange = (x > 4 && x <= 12);

    // 布尔值直接输出时，真是 1，假是 0。
    cout << (isEven && inRange) << ' '
         << (isEven || inRange) << ' '
         << (isEven != inRange) << ' '
         << (!isEven && !inRange);
    cout << '\n';
    return 0;
}
